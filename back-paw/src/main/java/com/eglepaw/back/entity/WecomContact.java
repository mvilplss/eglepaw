package com.eglepaw.back.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 企微联系人(DB通道, 来自设备端数据库解密同步的启发式提取)。
 * (device_id, profile, unionid) 唯一。
 */
@TableName("wecom_contact")
public class WecomContact {

    private Long id;

    private String deviceId;

    /** 企微账号 profile 目录名(设备端 app_data/Profiles/<md5>) */
    private String profile;

    /** 企微侧用户唯一标识(启发式提取, 可为空) */
    private String unionid;

    private String name;

    private String avatar;

    /** heuristic / parsed */
    private String source;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    public Long getId() { return id; }

    public void setId(Long id) { this.id = id; }

    public String getDeviceId() { return deviceId; }

    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getProfile() { return profile; }

    public void setProfile(String profile) { this.profile = profile; }

    public String getUnionid() { return unionid; }

    public void setUnionid(String unionid) { this.unionid = unionid; }

    public String getName() { return name; }

    public void setName(String name) { this.name = name; }

    public String getAvatar() { return avatar; }

    public void setAvatar(String avatar) { this.avatar = avatar; }

    public String getSource() { return source; }

    public void setSource(String source) { this.source = source; }

    public LocalDateTime getCreateTime() { return createTime; }

    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }

    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
