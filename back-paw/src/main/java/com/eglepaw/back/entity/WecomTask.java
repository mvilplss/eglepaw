package com.eglepaw.back.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 企微自动化任务, 三态闭环: QUEUED → DISPATCHED → SENT / NOT_SENT / UNVERIFIED
 * (REJECTED 为账号不可用拒单终态)。UNVERIFIED 禁止自动重试, 必须人工裁决。
 */
@TableName("wecom_task")
public class WecomTask {

    private Long id;

    private String taskId;

    private String deviceId;

    /** send_text / chat_read / scan_unread */
    private String opType;

    private String receiver;

    /** contact / group */
    private String receiverType;

    private String content;

    private String status;

    private String error;

    private String screenshot;

    private Integer attempts;

    private LocalDateTime dispatchTime;

    private LocalDateTime finishTime;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;

    public Long getId() { return id; }

    public void setId(Long id) { this.id = id; }

    public String getTaskId() { return taskId; }

    public void setTaskId(String taskId) { this.taskId = taskId; }

    public String getDeviceId() { return deviceId; }

    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getOpType() { return opType; }

    public void setOpType(String opType) { this.opType = opType; }

    public String getReceiver() { return receiver; }

    public void setReceiver(String receiver) { this.receiver = receiver; }

    public String getReceiverType() { return receiverType; }

    public void setReceiverType(String receiverType) { this.receiverType = receiverType; }

    public String getContent() { return content; }

    public void setContent(String content) { this.content = content; }

    public String getStatus() { return status; }

    public void setStatus(String status) { this.status = status; }

    public String getError() { return error; }

    public void setError(String error) { this.error = error; }

    public String getScreenshot() { return screenshot; }

    public void setScreenshot(String screenshot) { this.screenshot = screenshot; }

    public Integer getAttempts() { return attempts; }

    public void setAttempts(Integer attempts) { this.attempts = attempts; }

    public LocalDateTime getDispatchTime() { return dispatchTime; }

    public void setDispatchTime(LocalDateTime dispatchTime) { this.dispatchTime = dispatchTime; }

    public LocalDateTime getFinishTime() { return finishTime; }

    public void setFinishTime(LocalDateTime finishTime) { this.finishTime = finishTime; }

    public LocalDateTime getCreateTime() { return createTime; }

    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }

    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }

    public Integer getDeleted() { return deleted; }

    public void setDeleted(Integer deleted) { this.deleted = deleted; }
}
