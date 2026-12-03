package com.eglepaw.back.wecom;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.eglepaw.back.entity.WecomAccount;
import com.eglepaw.back.entity.WecomContact;
import com.eglepaw.back.entity.WecomTask;
import com.eglepaw.back.entity.WecomMessage;
import com.eglepaw.back.mapper.WecomAccountMapper;
import com.eglepaw.back.mapper.WecomTaskMapper;
import com.eglepaw.back.mapper.WecomMessageMapper;
import com.eglepaw.back.mapper.WecomContactMapper;
import com.eglepaw.back.gateway.WecomEventSink;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 消费设备 events/device 事件:
 *  1. WECOM_OP_RESULT → 任务三态闭态 + 截图留证 + chat_read 正文去重入库
 *  2. NOTIFICATION(企微包名) → 触发 chat_read(通知只当触发器, 正文以气泡解析为准);
 *     该会话已有在途 read 任务时合并为 pending 标记, 任务闭态后补读一次
 */
@Service
public class WecomIngestService implements WecomEventSink {

    private static final Logger log = LoggerFactory.getLogger(WecomIngestService.class);

    private static final String WECOM_PACKAGE = "com.tencent.wework";
    private static final String STATUS_QUEUED = "QUEUED";
    private static final String STATUS_DISPATCHED = "DISPATCHED";
    private static final String OP_CHAT_READ = "chat_read";
    private static final String OP_SCAN_UNREAD = "scan_unread";

    private final WecomTaskEngine taskEngine;
    private final WecomTaskMapper taskMapper;
    private final WecomMessageMapper messageMapper;
    private final WecomAccountMapper accountMapper;
    private final ScreenshotStore screenshotStore;
    private final WecomContactMapper contactMapper;
    private final WecomMediaStore mediaStore;

    /** 在途 read 任务(QUEUED/DISPATCHED)期间到达通知的会话; 任务闭态后各补读一次 */
    private final Set<String> pendingReRead = ConcurrentHashMap.newKeySet();

    public WecomIngestService(WecomTaskEngine taskEngine, WecomTaskMapper taskMapper,
                              WecomMessageMapper messageMapper, WecomAccountMapper accountMapper,
                              ScreenshotStore screenshotStore, WecomContactMapper contactMapper,
                              WecomMediaStore mediaStore) {
        this.taskEngine = taskEngine;
        this.taskMapper = taskMapper;
        this.messageMapper = messageMapper;
        this.accountMapper = accountMapper;
        this.screenshotStore = screenshotStore;
        this.contactMapper = contactMapper;
        this.mediaStore = mediaStore;
    }

    @Override
    public void onDeviceEvent(String deviceId, JsonNode params) {
        if (deviceId == null || params == null || !params.isObject()) {
            return;
        }
        String type = params.path("type").asText("");
        JsonNode payload = params.path("payload");
        switch (type) {
            case "WECOM_OP_RESULT" -> handleOpResult(deviceId, payload);
            case "NOTIFICATION", "NOTIFICATION_POSTED" -> handleNotification(deviceId, payload);
            case "WECOM_DB_SYNC" -> handleDbSync(deviceId, payload);
            default -> {
            }
        }
    }

    private void handleOpResult(String deviceId, JsonNode payload) {
        String taskId = payload.path("taskId").asText("");
        if (taskId.isEmpty()) {
            return;
        }
        String status = payload.path("status").asText("");
        String error = payload.path("error").asText(null);
        String opType = payload.path("opType").asText("");

        String screenshotFile = screenshotStore.save(taskId, payload.path("screenshotBase64").asText(null));

        boolean isSend = "send_text".equals(opType);
        // send_text: SENT 即终态; chat_read/scan_unread: 有报即视为完成(SENT)
        String closedStatus = switch (status) {
            case "SENT" -> "SENT";
            case "NOT_SENT" -> "NOT_SENT";
            case "UNVERIFIED" -> "UNVERIFIED";
            default -> null;
        };
        if (closedStatus != null) {
            taskEngine.completeTask(taskId, closedStatus, error, screenshotFile);
        }

        // 在途期间有新通知的会话 → 闭态后补读一次, 拉走任务执行期间新到的消息
        // (读任务失败亦补读, 兼作重试)
        if (closedStatus != null && !isSend) {
            WecomTask readTask = taskMapper.selectOne(new LambdaQueryWrapper<WecomTask>()
                    .eq(WecomTask::getTaskId, taskId)
                    .last("LIMIT 1"));
            if (readTask != null
                    && pendingReRead.remove(deviceId + "|" + readTask.getReceiver())) {
                taskEngine.submitRead(deviceId, OP_CHAT_READ, readTask.getReceiver(),
                        readTask.getReceiverType());
                log.info("pending re-read triggered: deviceId={} conversation={}",
                        deviceId, readTask.getReceiver());
            }
        }

        // 风控弹窗 → 自动熔断账号
        if (error != null && error.contains("RATE_LIMIT_POPUP")) {
            WecomAccount account = accountMapper.selectOne(new LambdaQueryWrapper<WecomAccount>()
                    .eq(WecomAccount::getDeviceId, deviceId)
                    .last("LIMIT 1"));
            if (account != null && !"banned".equals(account.getStatus())) {
                account.setStatus("banned");
                accountMapper.updateById(account);
                log.warn("account banned by risk popup: deviceId={}", deviceId);
            }
        }

        // 正文入库(chat_read / scan_unread / send_text 都可携带)
        JsonNode messages = payload.path("messages");
        if (messages.isArray() && !messages.isEmpty()) {
            String source = isSend ? "chat_read" : ("scan_unread".equals(opType) ? "scan" : "chat_read");
            String conversation = payload.path("conversation").asText(
                    messages.get(0).path("sender").asText(""));
            for (JsonNode m : messages) {
                insertMessage(deviceId, m, conversation, source, isSend ? taskId : null);
            }
        }

        // 发出的消息也落 message_record(direction=out, 关联任务, 审计)
        if (isSend && "SENT".equals(status)) {
            WecomTask task = taskMapper.selectOne(new LambdaQueryWrapper<WecomTask>()
                    .eq(WecomTask::getTaskId, taskId)
                    .last("LIMIT 1"));
            if (task != null && task.getContent() != null) {
                insertOutMessage(deviceId, task);
            }
        }
        log.info("op result ingested: taskId={} opType={} status={} error={} shot={}",
                taskId, opType, status, error, screenshotFile);
    }

    private void handleNotification(String deviceId, JsonNode payload) {
        String pkg = payload.path("package").asText("");
        if (!WECOM_PACKAGE.equals(pkg)) {
            return;
        }
        String title = payload.path("title").asText("");
        if (title.isEmpty() || "企业微信".equals(title)) {
            return;
        }
        if (hasInFlightRead(deviceId, title)) {
            // 在途合并: 该会话已有排队/执行中的 read 任务, 标记后由闭态回调补读一次
            pendingReRead.add(deviceId + "|" + title);
            log.info("notification coalesced (read in flight): deviceId={} conversation={}",
                    deviceId, title);
            return;
        }
        pendingReRead.remove(deviceId + "|" + title);
        taskEngine.submitRead(deviceId, OP_CHAT_READ, title, "contact");
        log.info("notification -> chat_read: deviceId={} conversation={}", deviceId, title);
    }

    private boolean hasInFlightRead(String deviceId, String conversation) {
        Long count = taskMapper.selectCount(new LambdaQueryWrapper<WecomTask>()
                .eq(WecomTask::getDeviceId, deviceId)
                .eq(WecomTask::getReceiver, conversation)
                .in(WecomTask::getOpType, List.of(OP_CHAT_READ, OP_SCAN_UNREAD))
                .in(WecomTask::getStatus, List.of(STATUS_QUEUED, STATUS_DISPATCHED)));
        return count != null && count > 0;
    }

    private void insertMessage(String deviceId, JsonNode m, String conversation,
                               String source, String taskId) {
        String content = m.path("content").asText("");
        if (content.isEmpty()) {
            return;
        }
        String sender = m.path("sender").asText("");
        String direction = m.path("direction").asText("in");
        String sentAtText = m.path("sentAt").asText(null);

        WecomMessage record = new WecomMessage();
        record.setMsgKey(msgKey(deviceId, conversation, sender, content, sentAtText));
        record.setDeviceId(deviceId);
        record.setConversation(conversation);
        record.setDirection(direction);
        record.setSender(sender);
        record.setContent(content);
        record.setMsgType(m.path("msgType").asText("text"));
        record.setTimePrecision(m.path("timePrecision").asText("none"));
        record.setTaskId(taskId);
        record.setSource(source);
        if (sentAtText != null) {
            try {
                record.setSentAt(LocalDateTime.parse(sentAtText));
            } catch (Exception ignored) {
            }
        }
        try {
            messageMapper.insert(record);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // msg_key 去重: 重复读取天然幂等
        }
    }

    private void insertOutMessage(String deviceId, WecomTask task) {
        String msgKey = msgKey(deviceId, task.getReceiver(), "", task.getContent(),
                LocalDateTime.now().toString());
        WecomMessage record = new WecomMessage();
        record.setMsgKey(msgKey);
        record.setDeviceId(deviceId);
        record.setConversation(task.getReceiver());
        record.setDirection("out");
        record.setSender("");
        record.setContent(task.getContent());
        record.setMsgType("text");
        record.setTimePrecision("none");
        record.setTaskId(task.getTaskId());
        record.setSource("task");
        record.setSentAt(LocalDateTime.now());
        try {
            messageMapper.insert(record);
        } catch (org.springframework.dao.DuplicateKeyException ignored) {
        }
    }

    private String msgKey(String deviceId, String conversation, String sender, String content, String sentAt) {
        // 时间桶到分钟: 同一分钟内同内容的重复采集视为同一条
        String bucket = sentAt == null ? "" : sentAt.substring(0, Math.min(16, sentAt.length()));
        String raw = deviceId + "|" + conversation + "|" + sender + "|" + content + "|" + bucket;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return raw;
        }
    }

    // ---------- DB 通道 (wecom.db_sync 事件, root+数据库解密, timePrecision=exact) ----------

    private void handleDbSync(String deviceId, JsonNode payload) {
        String syncId = payload.path("syncId").asText("");
        String phase = payload.path("phase").asText("");
        switch (phase) {
            case "messages" -> ingestDbMessages(deviceId, payload);
            case "contacts" -> ingestDbContacts(deviceId, payload);
            case "media" -> ingestDbMedia(deviceId, payload);
            case "done" -> log.info("db sync done: syncId={} totalMessages={} profiles={}",
                    syncId, payload.path("totalMessages").asInt(), payload.path("profiles"));
            case "error" -> log.warn("db sync failed: syncId={} error={}",
                    syncId, payload.path("error").asText(""));
            default -> {
            }
        }
    }

    /** phase=media: 设备端按 rid 拉回的媒体字节 → 落盘 + 回填 wecom_message.media_path */
    private void ingestDbMedia(String deviceId, JsonNode payload) {
        long rid = payload.path("rid").asLong();
        String error = payload.path("error").asText("");
        if (!error.isEmpty()) {
            log.warn("db media fetch failed: deviceId={} rid={} error={}", deviceId, rid, error);
            return;
        }
        if (rid <= 0) {
            return;
        }
        String base64 = payload.path("base64").asText("");
        if (base64.isEmpty()) {
            log.warn("db media event without bytes: deviceId={} rid={}", deviceId, rid);
            return;
        }
        String saved = mediaStore.save(rid, payload.path("md5").asText(""),
                payload.path("mime").asText(""), base64);
        if (saved == null) {
            log.warn("db media save failed: deviceId={} rid={}", deviceId, rid);
            return;
        }
        WecomMessage update = new WecomMessage();
        update.setMediaPath(saved);
        messageMapper.update(update, new LambdaUpdateWrapper<WecomMessage>()
                .eq(WecomMessage::getDeviceId, deviceId)
                .eq(WecomMessage::getRid, rid));
        log.info("db media saved: deviceId={} rid={} file={} source={} size={}",
                deviceId, rid, saved, payload.path("source").asText(""),
                payload.path("size").asInt());
    }

    private void ingestDbMessages(String deviceId, JsonNode payload) {
        String profile = payload.path("profile").asText("");
        JsonNode rows = payload.path("rows");
        if (!rows.isArray() || rows.isEmpty()) {
            return;
        }
        int inserted = 0;
        for (JsonNode row : rows) {
            long rid = row.path("rid").asLong();
            if (rid <= 0) {
                continue;
            }
            String convName = row.path("convName").asText("");
            String conversation = convName.isEmpty() ? "#" + row.path("convId").asLong() : convName;
            String sender = String.valueOf(row.path("senderId").asLong());
            long sendTimeSec = row.path("sendTime").asLong();
            String text = row.path("text").asText("");
            int contentType = row.path("contentType").asInt();
            String msgType = switch (contentType) {
                case 0, 1, 2 -> "text";
                case 101, 105 -> "media";
                case 573 -> "system";
                default -> "other";
            };
            String content = text.isEmpty() ? "[" + msgType + " #" + rid + "]" : text;
            String direction = "out".equals(row.path("dir").asText("")) ? "out" : "in";
            String cdnUrl = row.path("cdnUrl").asText("");
            String mediaMd5 = row.path("md5").asText("");
            long cachedSize = row.path("cachedSize").asLong(-1L);

            WecomMessage record = new WecomMessage();
            // db 通道: rid 在账号内稳定唯一, msg_key 不掺派生字段(msgType 等), 保证升级后幂等
            record.setMsgKey(msgKey(deviceId, "db|" + profile, String.valueOf(rid), "", ""));
            record.setDeviceId(deviceId);
            record.setConversation(conversation);
            record.setDirection(direction);
            record.setSender(sender);
            record.setContent(content);
            record.setMsgType(msgType);
            record.setTimePrecision("exact");
            record.setSource("db");
            record.setRid(rid);
            if (!cdnUrl.isEmpty()) {
                record.setMediaUrl(cdnUrl.length() > 1024 ? cdnUrl.substring(0, 1024) : cdnUrl);
            }
            if (!mediaMd5.isEmpty()) {
                record.setMediaMd5(mediaMd5);
            }
            if (cachedSize >= 0) {
                record.setMediaSize(cachedSize);
            }
            if (sendTimeSec > 0) {
                record.setSentAt(LocalDateTime.ofInstant(
                        java.time.Instant.ofEpochSecond(sendTimeSec),
                        java.time.ZoneId.systemDefault()));
            }
            try {
                messageMapper.insert(record);
                inserted += 1;
            } catch (org.springframework.dao.DuplicateKeyException ignored) {
                // rid 水位去重: 重复同步天然幂等
            }
        }
        if (inserted > 0) {
            log.info("db sync messages ingested: deviceId={} profile={} inserted={}/{}",
                    deviceId, profile, inserted, rows.size());
        }
    }

    private void ingestDbContacts(String deviceId, JsonNode payload) {
        String profile = payload.path("profile").asText("");
        JsonNode rows = payload.path("rows");
        if (!rows.isArray() || rows.isEmpty()) {
            return;
        }
        int upserted = 0;
        for (JsonNode row : rows) {
            String name = row.path("name").asText("");
            String unionid = row.path("unionid").asText("");
            if (name.isEmpty() && unionid.isEmpty()) {
                continue;
            }
            LambdaQueryWrapper<WecomContact> query = new LambdaQueryWrapper<WecomContact>()
                    .eq(WecomContact::getDeviceId, deviceId)
                    .eq(WecomContact::getProfile, profile)
                    .eq(unionid.isEmpty(), WecomContact::getName, name);
            if (!unionid.isEmpty()) {
                query.eq(WecomContact::getUnionid, unionid);
            }
            WecomContact contact = contactMapper.selectOne(query.last("LIMIT 1"));
            if (contact == null) {
                contact = new WecomContact();
                contact.setDeviceId(deviceId);
                contact.setProfile(profile);
            }
            boolean changed = false;
            if (!name.isEmpty() && !name.equals(contact.getName())) {
                contact.setName(name);
                changed = true;
            }
            if (!unionid.isEmpty() && !unionid.equals(contact.getUnionid())) {
                contact.setUnionid(unionid);
                changed = true;
            }
            String avatar = row.path("avatar").asText("");
            if (!avatar.isEmpty() && !avatar.equals(contact.getAvatar())) {
                contact.setAvatar(avatar);
                changed = true;
            }
            if (contact.getId() == null || changed) {
                contact.setSource("heuristic");
                contactMapper.insertOrUpdate(contact);
                upserted += 1;
            }
        }
        if (upserted > 0) {
            log.info("db sync contacts ingested: deviceId={} profile={} upserted={}/{}",
                    deviceId, profile, upserted, rows.size());
        }
    }
}
