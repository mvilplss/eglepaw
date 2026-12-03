package com.eglepaw.back.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 企微消息记录(收+发全量正文), msg_key 唯一去重。
 */
@TableName("wecom_message")
public class WecomMessage {

    private Long id;

    private String msgKey;

    private String deviceId;

    private String conversation;

    /** in / out */
    private String direction;

    private String sender;

    private String content;

    /** text / image / link / other */
    private String msgType;

    private LocalDateTime sentAt;

    /** marker / none */
    private String timePrecision;

    private String taskId;

    /** notification / scan */
    private String source;

    /** 设备端消息库主键(db通道,媒体拉取定位) */
    private Long rid;

    private String mediaUrl;

    private String mediaMd5;

    private Long mediaSize;

    /** back-paw 落盘文件名(媒体拉取后) */
    private String mediaPath;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    public Long getId() { return id; }

    public void setId(Long id) { this.id = id; }

    public String getMsgKey() { return msgKey; }

    public void setMsgKey(String msgKey) { this.msgKey = msgKey; }

    public String getDeviceId() { return deviceId; }

    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getConversation() { return conversation; }

    public void setConversation(String conversation) { this.conversation = conversation; }

    public String getDirection() { return direction; }

    public void setDirection(String direction) { this.direction = direction; }

    public String getSender() { return sender; }

    public void setSender(String sender) { this.sender = sender; }

    public String getContent() { return content; }

    public void setContent(String content) { this.content = content; }

    public String getMsgType() { return msgType; }

    public void setMsgType(String msgType) { this.msgType = msgType; }

    public LocalDateTime getSentAt() { return sentAt; }

    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }

    public String getTimePrecision() { return timePrecision; }

    public void setTimePrecision(String timePrecision) { this.timePrecision = timePrecision; }

    public String getTaskId() { return taskId; }

    public void setTaskId(String taskId) { this.taskId = taskId; }

    public String getSource() { return source; }

    public void setSource(String source) { this.source = source; }

    public Long getRid() { return rid; }

    public void setRid(Long rid) { this.rid = rid; }

    public String getMediaUrl() { return mediaUrl; }

    public void setMediaUrl(String mediaUrl) { this.mediaUrl = mediaUrl; }

    public String getMediaMd5() { return mediaMd5; }

    public void setMediaMd5(String mediaMd5) { this.mediaMd5 = mediaMd5; }

    public Long getMediaSize() { return mediaSize; }

    public void setMediaSize(Long mediaSize) { this.mediaSize = mediaSize; }

    public String getMediaPath() { return mediaPath; }

    public void setMediaPath(String mediaPath) { this.mediaPath = mediaPath; }

    public LocalDateTime getCreateTime() { return createTime; }

    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
