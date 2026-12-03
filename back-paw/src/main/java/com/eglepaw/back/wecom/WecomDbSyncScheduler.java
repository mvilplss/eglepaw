package com.eglepaw.back.wecom;

import com.eglepaw.back.gateway.ConnectionRegistry;
import com.eglepaw.back.service.RpcService;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 定时触发在线设备的企微 DB 增量同步。
 *
 * wecom.db-sync.auto-interval-seconds: 触发间隔(秒), 0=关闭, 默认 300。
 * 设备端有单飞保护(同一时刻仅一个 sync), 冲突时 RPC 返回错误, 按吞掉处理;
 * 增量同步在 key 缓存命中时仅需数秒, 常态开销极小; 重登轮换 key 后自动
 * 回退全量内存扫描, 无需人工干预。
 */
@Service
public class WecomDbSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(WecomDbSyncScheduler.class);

    private final ConnectionRegistry registry;
    private final RpcService rpcService;
    private final ScheduledExecutorService scheduler;

    public WecomDbSyncScheduler(
            ConnectionRegistry registry,
            RpcService rpcService,
            @Value("${wecom.db-sync.auto-interval-seconds:300}") long intervalSeconds) {
        this.registry = registry;
        this.rpcService = rpcService;
        if (intervalSeconds > 0) {
            this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "wecom-db-sync-sched");
                t.setDaemon(true);
                return t;
            });
            scheduler.scheduleWithFixedDelay(
                    this::tick, intervalSeconds, intervalSeconds, TimeUnit.SECONDS);
            log.info("wecom db auto-sync enabled: interval={}s", intervalSeconds);
        } else {
            this.scheduler = null;
            log.info("wecom db auto-sync disabled (auto-interval-seconds=0)");
        }
    }

    private void tick() {
        // 同一设备可能持多个 token 连接, 去重后逐台触发
        registry.onlineTokenToDevice().values().stream().distinct().forEach(deviceId -> {
            try {
                ObjectNode params = JsonNodeFactory.instance.objectNode();
                rpcService.dispatch(deviceId, "wecom/db/sync", params);
                log.debug("db auto-sync dispatched: deviceId={}", deviceId);
            } catch (Exception e) {
                // 设备端单飞保护 / 旧版本无此方法 / 未root设备 — 均为预期, 降级为 debug
                log.debug("db auto-sync skipped: deviceId={} reason={}", deviceId, e.getMessage());
            }
        });
    }

    @PreDestroy
    public void shutdown() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }
}
