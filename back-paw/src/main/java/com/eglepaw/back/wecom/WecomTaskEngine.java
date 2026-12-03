package com.eglepaw.back.wecom;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.eglepaw.back.common.BusinessException;
import com.eglepaw.back.entity.WecomAccount;
import com.eglepaw.back.entity.WecomTask;
import com.eglepaw.back.gateway.ConnectionRegistry;
import com.eglepaw.back.mapper.WecomAccountMapper;
import com.eglepaw.back.mapper.WecomTaskMapper;
import com.eglepaw.back.service.RpcService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 企微任务引擎: 每设备 FIFO 队列(收消息优先于发消息), 串行下发,
 * 120s 无回报 → UNVERIFIED, 服务端重启自动恢复。
 *
 * 三态闭环铁律: UNVERIFIED 禁止自动重试 — 只能人工看截图裁决
 * (retry 重入队 / mark-sent 确认已发出), 杜绝重复发送骚扰客户。
 */
@Service
public class WecomTaskEngine {

    private static final Logger log = LoggerFactory.getLogger(WecomTaskEngine.class);

    /** 下发后无回报的超时上限 */
    private static final long EXEC_TIMEOUT_SECONDS = 120;

    /** 离线/漏通知后的兜底重派扫描周期 */
    private static final long SWEEP_SECONDS = 20;

    private static final String OP_SEND_TEXT = "send_text";
    private static final String STATUS_QUEUED = "QUEUED";
    private static final String STATUS_DISPATCHED = "DISPATCHED";
    private static final String STATUS_UNVERIFIED = "UNVERIFIED";

    private final WecomTaskMapper taskMapper;
    private final WecomAccountMapper accountMapper;
    private final RpcService rpcService;
    private final ConnectionRegistry registry;
    private final WecomRateLimiter rateLimiter;

    private final Map<String, DeviceQueue> queues = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(2);
    private final java.util.concurrent.ExecutorService dispatchPool =
            Executors.newFixedThreadPool(4);
    private final Map<String, ScheduledFuture<?>> timeoutFutures = new ConcurrentHashMap<>();

    private static class DeviceQueue {
        final ConcurrentLinkedDeque<WecomTask> receive = new ConcurrentLinkedDeque<>();
        final ConcurrentLinkedDeque<WecomTask> send = new ConcurrentLinkedDeque<>();
        volatile boolean dispatching = false;
    }

    public WecomTaskEngine(WecomTaskMapper taskMapper, WecomAccountMapper accountMapper,
                           RpcService rpcService, ConnectionRegistry registry,
                           WecomRateLimiter rateLimiter) {
        this.taskMapper = taskMapper;
        this.accountMapper = accountMapper;
        this.rpcService = rpcService;
        this.registry = registry;
        this.rateLimiter = rateLimiter;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnBoot() {
        // 重启时 DISPATCHED 任务失去超时监控 → 统一转 UNVERIFIED 人工裁决
        List<WecomTask> dispatched = taskMapper.selectList(new LambdaQueryWrapper<WecomTask>()
                .eq(WecomTask::getStatus, STATUS_DISPATCHED));
        for (WecomTask task : dispatched) {
            task.setStatus(STATUS_UNVERIFIED);
            task.setError("GATEWAY_RESTARTED");
            task.setFinishTime(LocalDateTime.now());
            taskMapper.updateById(task);
        }
        // 遗留 QUEUED 重新入队
        List<WecomTask> queued = taskMapper.selectList(new LambdaQueryWrapper<WecomTask>()
                .eq(WecomTask::getStatus, STATUS_QUEUED));
        for (WecomTask task : queued) {
            enqueueMemory(task);
        }
        log.info("wecom task engine recovered: dispatched->unverified={}, queued={}",
                dispatched.size(), queued.size());
        scheduler.scheduleWithFixedDelay(this::sweep, SWEEP_SECONDS, SWEEP_SECONDS, TimeUnit.SECONDS);
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
        dispatchPool.shutdownNow();
    }

    /** 业务侧提交发送任务。账号不可用 → REJECTED 落档 + 429。 */
    public String submitSend(String deviceId, String receiver, String receiverType, String content) {
        WecomAccount account = accountMapper.selectOne(new LambdaQueryWrapper<WecomAccount>()
                .eq(WecomAccount::getDeviceId, deviceId)
                .last("LIMIT 1"));
        String reject = rateLimiter.checkSend(account);
        if (reject != null) {
            persistTask(deviceId, "send_text", receiver, receiverType, content, "REJECTED", reject);
            throw new BusinessException(429, reject);
        }
        WecomTask task = persistTask(deviceId, "send_text", receiver, receiverType, content,
                STATUS_QUEUED, null);
        enqueueMemory(task);
        notify(deviceId);
        return task.getTaskId();
    }

    /** 提交收消息任务(chat_read/scan_unread), 进入接收优先队列。 */
    public String submitRead(String deviceId, String opType, String conversation, String receiverType) {
        WecomTask task = persistTask(deviceId, opType, conversation,
                receiverType == null ? "contact" : receiverType, null, STATUS_QUEUED, null);
        enqueueMemory(task);
        notify(deviceId);
        return task.getTaskId();
    }

    /** op 结果回报闭态。 */
    public void completeTask(String taskId, String status, String error, String screenshotFile) {
        WecomTask task = taskMapper.selectOne(new LambdaQueryWrapper<WecomTask>()
                .eq(WecomTask::getTaskId, taskId)
                .last("LIMIT 1"));
        if (task == null) {
            log.warn("completeTask for unknown taskId={}", taskId);
            return;
        }
        if (!STATUS_DISPATCHED.equals(task.getStatus()) && !STATUS_QUEUED.equals(task.getStatus())) {
            // 超时先行转了 UNVERIFIED, 迟到的回报不覆盖人工态
            log.info("late result ignored: taskId={} dbStatus={} result={}", taskId, task.getStatus(), status);
            return;
        }
        task.setStatus(status);
        task.setError(error);
        if (screenshotFile != null) {
            task.setScreenshot(screenshotFile);
        }
        task.setFinishTime(LocalDateTime.now());
        taskMapper.updateById(task);
        cancelTimeout(taskId);
        notify(task.getDeviceId());
    }

    /** 人工重试: NOT_SENT/UNVERIFIED → 重新入队(UNVERIFIED 必须人工触发)。 */
    public void retry(String taskId) {
        WecomTask task = requireTask(taskId);
        String status = task.getStatus();
        if (!"NOT_SENT".equals(status) && !STATUS_UNVERIFIED.equals(status)) {
            throw new BusinessException(400, "仅 NOT_SENT/UNVERIFIED 任务可重试, 当前: " + status);
        }
        task.setStatus(STATUS_QUEUED);
        task.setError(null);
        task.setAttempts(task.getAttempts() == null ? 1 : task.getAttempts() + 1);
        taskMapper.updateById(task);
        enqueueMemory(task);
        notify(task.getDeviceId());
    }

    /** 人工确认已发出: UNVERIFIED → SENT 终态。 */
    public void markSent(String taskId) {
        WecomTask task = requireTask(taskId);
        if (!STATUS_UNVERIFIED.equals(task.getStatus())) {
            throw new BusinessException(400, "仅 UNVERIFIED 任务可人工确认, 当前: " + task.getStatus());
        }
        task.setStatus("SENT");
        task.setError("MANUAL_CONFIRMED");
        task.setFinishTime(LocalDateTime.now());
        taskMapper.updateById(task);
        notify(task.getDeviceId());
    }

    private void enqueueMemory(WecomTask task) {
        DeviceQueue q = queues.computeIfAbsent(task.getDeviceId(), k -> new DeviceQueue());
        if ("send_text".equals(task.getOpType())) {
            q.send.add(task);
        } else {
            q.receive.add(task);
        }
    }

    private void notify(String deviceId) {
        dispatchPool.execute(() -> dispatchLoop(deviceId));
    }

    private void dispatchLoop(String deviceId) {
        DeviceQueue q = queues.computeIfAbsent(deviceId, k -> new DeviceQueue());
        synchronized (q) {
            if (q.dispatching) {
                return;
            }
            q.dispatching = true;
        }
        try {
            while (true) {
                WecomTask task = q.receive.poll();
                if (task == null) {
                    task = q.send.poll();
                }
                if (task == null) {
                    return;
                }
                if (!registry.isDeviceOnline(deviceId)) {
                    // 设备离线: 任务留在内存队列, 等待 sweep/重连后重派
                    enqueueMemory(task);
                    return;
                }
                if (!STATUS_QUEUED.equals(task.getStatus())) {
                    continue;
                }
                boolean dispatched = dispatchOne(deviceId, task);
                if (!dispatched) {
                    enqueueMemory(task);
                    return;
                }
            }
        } finally {
            synchronized (q) {
                q.dispatching = false;
            }
            // 防止 dispatch 期间有新任务入队但循环已退出
            DeviceQueue q2 = queues.get(deviceId);
            if (q2 != null && (!q2.receive.isEmpty() || !q2.send.isEmpty())) {
                notify(deviceId);
            }
        }
    }

    /** @return true=设备受理(DISPATCHED), false=暂时不可派(留队) */
    private boolean dispatchOne(String deviceId, WecomTask task) {
        ObjectNode params = new ObjectNode(com.fasterxml.jackson.databind.node.JsonNodeFactory.instance);
        params.put("taskId", task.getTaskId());
        params.put("opType", task.getOpType());
        if (task.getReceiver() != null) params.put("receiver", task.getReceiver());
        params.put("receiverType", task.getReceiverType() == null ? "contact" : task.getReceiverType());
        if (task.getContent() != null) params.put("content", task.getContent());

        try {
            JsonNode resp = rpcService.dispatch(deviceId, "wecom/op/execute", params);
            if (!"success".equals(resp.path("status").asText(""))) {
                log.warn("device rejected op: taskId={} resp={}", task.getTaskId(), resp);
                return false;
            }
        } catch (Exception e) {
            log.warn("dispatch failed, keep queued: taskId={} err={}", task.getTaskId(), e.getMessage());
            return false;
        }

        task.setStatus(STATUS_DISPATCHED);
        task.setDispatchTime(LocalDateTime.now());
        task.setAttempts(task.getAttempts() == null ? 1 : task.getAttempts() + 1);
        taskMapper.updateById(task);

        if (OP_SEND_TEXT.equals(task.getOpType())) {
            WecomAccount account = accountMapper.selectOne(new LambdaQueryWrapper<WecomAccount>()
                    .eq(WecomAccount::getDeviceId, deviceId)
                    .last("LIMIT 1"));
            if (account != null) {
                rateLimiter.markSent(account);
            }
        }
        ScheduledFuture<?> f = scheduler.schedule(
                () -> onExecTimeout(task.getTaskId()), EXEC_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        timeoutFutures.put(task.getTaskId(), f);
        return true;
    }

    private void onExecTimeout(String taskId) {
        timeoutFutures.remove(taskId);
        WecomTask task = taskMapper.selectOne(new LambdaQueryWrapper<WecomTask>()
                .eq(WecomTask::getTaskId, taskId)
                .last("LIMIT 1"));
        if (task != null && STATUS_DISPATCHED.equals(task.getStatus())) {
            task.setStatus(STATUS_UNVERIFIED);
            task.setError("EXEC_TIMEOUT_NO_REPORT");
            task.setFinishTime(LocalDateTime.now());
            taskMapper.updateById(task);
            log.warn("exec timeout -> UNVERIFIED: taskId={}", taskId);
            notify(task.getDeviceId());
        }
    }

    private void cancelTimeout(String taskId) {
        ScheduledFuture<?> f = timeoutFutures.remove(taskId);
        if (f != null) {
            f.cancel(false);
        }
    }

    /** 兜底扫描: 有 QUEUED 任务的设备定期重派(覆盖离线恢复/漏通知)。 */
    private void sweep() {
        try {
            for (Map.Entry<String, DeviceQueue> e : queues.entrySet()) {
                DeviceQueue q = e.getValue();
                if (!q.receive.isEmpty() || !q.send.isEmpty()) {
                    notify(e.getKey());
                }
            }
            // 内存队列丢失(重启后只恢复 DB)的场景: 扫 DB 兜底
            List<WecomTask> queued = taskMapper.selectList(new LambdaQueryWrapper<WecomTask>()
                    .eq(WecomTask::getStatus, STATUS_QUEUED)
                    .isNull(WecomTask::getDispatchTime));
            for (WecomTask task : queued) {
                if (queueContains(queues.get(task.getDeviceId()), task.getTaskId())) {
                    continue;
                }
                enqueueMemory(task);
                notify(task.getDeviceId());
            }
        } catch (Exception e) {
            log.error("sweep failed", e);
        }
    }

    private boolean queueContains(DeviceQueue q, String taskId) {
        if (q == null) return false;
        for (WecomTask t : q.receive) {
            if (t.getTaskId().equals(taskId)) return true;
        }
        for (WecomTask t : q.send) {
            if (t.getTaskId().equals(taskId)) return true;
        }
        return false;
    }

    private WecomTask persistTask(String deviceId, String opType, String receiver,
                                  String receiverType, String content, String status, String error) {
        WecomTask task = new WecomTask();
        task.setTaskId("T" + Long.toString(System.currentTimeMillis(), 36) + UUID.randomUUID().toString().substring(0, 6));
        task.setDeviceId(deviceId);
        task.setOpType(opType);
        task.setReceiver(receiver);
        task.setReceiverType(receiverType == null ? "contact" : receiverType);
        task.setContent(content);
        task.setStatus(status);
        task.setError(error);
        task.setAttempts(0);
        taskMapper.insert(task);
        return task;
    }

    private WecomTask requireTask(String taskId) {
        WecomTask task = taskMapper.selectOne(new LambdaQueryWrapper<WecomTask>()
                .eq(WecomTask::getTaskId, taskId)
                .last("LIMIT 1"));
        if (task == null) {
            throw new BusinessException(404, "任务不存在");
        }
        return task;
    }

    /** 供定时任务/测试使用: 队列概览 */
    public Map<String, int[]> queueOverview() {
        Map<String, int[]> overview = new ConcurrentHashMap<>();
        Iterator<Map.Entry<String, DeviceQueue>> it = queues.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, DeviceQueue> e = it.next();
            overview.put(e.getKey(), new int[]{e.getValue().receive.size(), e.getValue().send.size()});
        }
        return overview;
    }
}
