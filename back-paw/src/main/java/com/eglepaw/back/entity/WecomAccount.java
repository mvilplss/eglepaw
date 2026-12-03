package com.eglepaw.back.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 企微账号(与设备一一绑定), 承载账号状态(含风控弹窗自动 ban)与最近发送时间。
 */
@TableName("wecom_account")
public class WecomAccount {

    private Long id;

    private String deviceId;

    private String accountName;

    /** normal / paused / banned */
    private String status;

    private LocalDateTime lastSendTime;

    private Integer offlineCount;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;

    public Long getId() { return id; }

    public void setId(Long id) { this.id = id; }

    public String getDeviceId() { return deviceId; }

    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getAccountName() { return accountName; }

    public void setAccountName(String accountName) { this.accountName = accountName; }

    public String getStatus() { return status; }

    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getLastSendTime() { return lastSendTime; }

    public void setLastSendTime(LocalDateTime lastSendTime) { this.lastSendTime = lastSendTime; }

    public Integer getOfflineCount() { return offlineCount; }

    public void setOfflineCount(Integer offlineCount) { this.offlineCount = offlineCount; }

    public LocalDateTime getCreateTime() { return createTime; }

    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }

    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }

    public Integer getDeleted() { return deleted; }

    public void setDeleted(Integer deleted) { this.deleted = deleted; }
}
