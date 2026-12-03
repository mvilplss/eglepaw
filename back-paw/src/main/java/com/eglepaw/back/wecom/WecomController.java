package com.eglepaw.back.wecom;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.eglepaw.back.common.BusinessException;
import com.eglepaw.back.common.Result;
import com.eglepaw.back.entity.WecomAccount;
import com.eglepaw.back.entity.WecomContact;
import com.eglepaw.back.entity.WecomTask;
import com.eglepaw.back.mapper.WecomAccountMapper;
import com.eglepaw.back.mapper.WecomContactMapper;
import com.eglepaw.back.mapper.WecomTaskMapper;
import com.eglepaw.back.mapper.WecomMessageMapper;
import com.eglepaw.back.entity.WecomMessage;
import com.eglepaw.back.dto.MessageSubmitRequest;
import com.eglepaw.back.dto.TaskItem;
import com.eglepaw.back.dto.InboxItem;
import com.eglepaw.back.dto.AccountItem;
import com.eglepaw.back.dto.PageResult;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 企微自动化管理接口(JWT 保护, /api/admin/*)。
 * 发消息三态闭环: POST messages → QUEUED → DISPATCHED → SENT/NOT_SENT/UNVERIFIED。
 * UNVERIFIED 禁止自动重试: 人工看截图后 retry(未发出) 或 mark-sent(已发出)。
 */
@RestController
@RequestMapping("/api/admin/wecom")
public class WecomController {

    private final WecomTaskEngine taskEngine;
    private final WecomTaskMapper taskMapper;
    private final WecomAccountMapper accountMapper;
    private final WecomMessageMapper messageMapper;
    private final ScreenshotStore screenshotStore;
    private final WecomContactMapper contactMapper;
    private final com.eglepaw.back.service.RpcService rpcService;
    private final WecomMediaStore mediaStore;

    public WecomController(WecomTaskEngine taskEngine, WecomTaskMapper taskMapper,
                           WecomAccountMapper accountMapper, WecomMessageMapper messageMapper,
                           ScreenshotStore screenshotStore, WecomContactMapper contactMapper,
                           com.eglepaw.back.service.RpcService rpcService, WecomMediaStore mediaStore) {
        this.taskEngine = taskEngine;
        this.taskMapper = taskMapper;
        this.accountMapper = accountMapper;
        this.messageMapper = messageMapper;
        this.screenshotStore = screenshotStore;
        this.contactMapper = contactMapper;
        this.rpcService = rpcService;
        this.mediaStore = mediaStore;
    }

    // ---------- accounts ----------

    @PostMapping("/accounts")
    public Result<AccountItem> upsertAccount(@RequestBody Map<String, Object> body) {
        String deviceId = str(body, "deviceId");
        if (deviceId == null || deviceId.isEmpty()) {
            throw new BusinessException(400, "deviceId 不能为空");
        }
        WecomAccount account = accountMapper.selectOne(new LambdaQueryWrapper<WecomAccount>()
                .eq(WecomAccount::getDeviceId, deviceId)
                .last("LIMIT 1"));
        if (account == null) {
            account = new WecomAccount();
            account.setDeviceId(deviceId);
            account.setStatus("normal");
        }
        account.setAccountName(str(body, "accountName"));
        accountMapper.insertOrUpdate(account);
        return Result.ok(AccountItem.of(account));
    }

    @GetMapping("/accounts")
    public Result<List<AccountItem>> accounts() {
        return Result.ok(accountMapper.selectList(null).stream().map(AccountItem::of).toList());
    }

    @PostMapping("/accounts/{id}/{action}")
    public Result<Void> accountAction(@PathVariable long id, @PathVariable String action) {
        WecomAccount account = accountMapper.selectById(id);
        if (account == null) {
            throw new BusinessException(404, "账号不存在");
        }
        switch (action) {
            case "pause" -> account.setStatus("paused");
            case "resume" -> account.setStatus("normal");
            case "ban" -> account.setStatus("banned");
            default -> throw new BusinessException(400, "未知操作: " + action);
        }
        accountMapper.updateById(account);
        return Result.ok();
    }

    // ---------- messaging ----------

    @PostMapping("/messages")
    public Result<Map<String, String>> sendMessage(@RequestBody MessageSubmitRequest request) {
        if (request.deviceId() == null || request.deviceId().isEmpty()) {
            throw new BusinessException(400, "deviceId 不能为空");
        }
        if (request.receiver() == null || request.receiver().isEmpty()) {
            throw new BusinessException(400, "receiver 不能为空");
        }
        if (request.content() == null || request.content().isEmpty()) {
            throw new BusinessException(400, "content 不能为空");
        }
        String taskId = taskEngine.submitSend(request.deviceId(), request.receiver(),
                request.receiverType() == null ? "contact" : request.receiverType(),
                request.content());
        return Result.ok(Map.of("taskId", taskId));
    }

    @PostMapping("/tasks/scan")
    public Result<Map<String, String>> triggerScan(@RequestBody Map<String, String> body) {
        String deviceId = body.get("deviceId");
        if (deviceId == null || deviceId.isEmpty()) {
            throw new BusinessException(400, "deviceId 不能为空");
        }
        String taskId = taskEngine.submitRead(deviceId, "scan_unread", null, null);
        return Result.ok(Map.of("taskId", taskId));
    }

    @PostMapping("/devices/{deviceId}/db-sync")
    public Result<Map<String, Object>> triggerDbSync(@PathVariable String deviceId,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        String syncId = "DB" + System.currentTimeMillis();
        var params = new com.fasterxml.jackson.databind.node.ObjectNode(
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance);
        params.put("syncId", syncId);
        if (body != null) {
            if (body.get("maxMessages") instanceof Number n) params.put("maxMessages", n.intValue());
            if (body.get("batch") instanceof Number n) params.put("batch", n.intValue());
            if (body.get("stride") instanceof Number n) params.put("stride", n.intValue());
            if (body.get("deep") instanceof Boolean b) params.put("deep", b);
            if (body.get("full") instanceof Boolean b) params.put("full", b);
        }
        rpcService.dispatch(deviceId, "wecom/db/sync", params);
        return Result.ok(Map.of("syncId", syncId, "queued", true));
    }

    @GetMapping("/devices/{deviceId}/contacts")
    public Result<List<WecomContact>> contacts(@PathVariable String deviceId,
                                               @RequestParam(defaultValue = "") String profile) {
        LambdaQueryWrapper<WecomContact> wrapper = new LambdaQueryWrapper<WecomContact>()
                .eq(WecomContact::getDeviceId, deviceId)
                .eq(!profile.isEmpty(), WecomContact::getProfile, profile)
                .orderByAsc(WecomContact::getId);
        return Result.ok(contactMapper.selectList(wrapper));
    }

    /** 按需拉取一条媒体消息的字节(设备端缓存命中或CDN下载), 结果经 WECOM_DB_SYNC(phase=media) 事件回填 */
    @PostMapping("/devices/{deviceId}/media")
    public Result<Map<String, Object>> fetchMedia(@PathVariable String deviceId,
                                                  @RequestBody Map<String, Object> body) {
        Object ridVal = body == null ? null : body.get("rid");
        if (!(ridVal instanceof Number n) || n.longValue() <= 0) {
            throw new BusinessException(400, "rid 必须为正整数");
        }
        var params = new com.fasterxml.jackson.databind.node.ObjectNode(
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance);
        params.put("rid", n.longValue());
        rpcService.dispatch(deviceId, "wecom/db/media", params);
        return Result.ok(Map.of("queued", true, "rid", n.longValue()));
    }

    @GetMapping("/media/{file}")
    public ResponseEntity<FileSystemResource> media(@PathVariable String file) {
        var path = mediaStore.resolve(file);
        if (!java.nio.file.Files.isRegularFile(path)) {
            throw new BusinessException(404, "媒体文件不存在");
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(mediaStore.contentType(file)))
                .body(new FileSystemResource(path));
    }

    @PostMapping("/tasks/{taskId}/read")
    public Result<Map<String, String>> triggerRead(@PathVariable String taskId) {
        WecomTask task = requireTask(taskId);
        String newTaskId = taskEngine.submitRead(task.getDeviceId(), "chat_read",
                task.getReceiver(), task.getReceiverType());
        return Result.ok(Map.of("taskId", newTaskId));
    }

    // ---------- tasks ----------

    @GetMapping("/tasks")
    public Result<PageResult<TaskItem>> tasks(@RequestParam(defaultValue = "1") long page,
                                              @RequestParam(defaultValue = "20") long size,
                                              @RequestParam(required = false) String deviceId,
                                              @RequestParam(required = false) String status,
                                              @RequestParam(required = false) String opType) {
        LambdaQueryWrapper<WecomTask> wrapper = new LambdaQueryWrapper<WecomTask>()
                .eq(deviceId != null && !deviceId.isEmpty(), WecomTask::getDeviceId, deviceId)
                .eq(status != null && !status.isEmpty(), WecomTask::getStatus, status)
                .eq(opType != null && !opType.isEmpty(), WecomTask::getOpType, opType)
                .orderByDesc(WecomTask::getCreateTime);
        Page<WecomTask> result = taskMapper.selectPage(new Page<>(page, Math.min(size, 200)), wrapper);
        List<TaskItem> items = result.getRecords().stream().map(TaskItem::of).toList();
        return Result.ok(PageResult.of(items, result.getTotal(), page, size));
    }

    @PostMapping("/tasks/{taskId}/retry")
    public Result<Void> retry(@PathVariable String taskId) {
        taskEngine.retry(taskId);
        return Result.ok();
    }

    @PostMapping("/tasks/{taskId}/mark-sent")
    public Result<Void> markSent(@PathVariable String taskId) {
        taskEngine.markSent(taskId);
        return Result.ok();
    }

    // ---------- inbox ----------

    @GetMapping("/inbox")
    public Result<PageResult<InboxItem>> inbox(@RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "50") long size,
                                               @RequestParam(required = false) String deviceId,
                                               @RequestParam(required = false) String conversation,
                                               @RequestParam(required = false) String source) {
        LambdaQueryWrapper<WecomMessage> wrapper = new LambdaQueryWrapper<WecomMessage>()
                .eq(deviceId != null && !deviceId.isEmpty(), WecomMessage::getDeviceId, deviceId)
                .eq(conversation != null && !conversation.isEmpty(), WecomMessage::getConversation, conversation)
                .eq(source != null && !source.isEmpty(), WecomMessage::getSource, source)
                .orderByDesc(WecomMessage::getCreateTime);
        Page<WecomMessage> result = messageMapper.selectPage(new Page<>(page, Math.min(size, 200)), wrapper);
        List<InboxItem> items = result.getRecords().stream().map(InboxItem::of).toList();
        return Result.ok(PageResult.of(items, result.getTotal(), page, size));
    }

    // ---------- screenshots ----------

    @GetMapping("/screenshots/{file}")
    public ResponseEntity<FileSystemResource> screenshot(@PathVariable String file) {
        var path = screenshotStore.resolve(file);
        if (!java.nio.file.Files.isRegularFile(path)) {
            throw new BusinessException(404, "截图不存在");
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .body(new FileSystemResource(path));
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

    private String str(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? null : v.toString();
    }
}
