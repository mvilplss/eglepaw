CREATE TABLE IF NOT EXISTS `user` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `username`    VARCHAR(64)  NOT NULL COMMENT '用户名',
    `password`    VARCHAR(128) NOT NULL COMMENT '密码(bcrypt)',
    `nickname`    VARCHAR(64)           DEFAULT NULL COMMENT '昵称',
    `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '状态:1启用 0禁用',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除:0否 1是',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='管理端用户';

CREATE TABLE IF NOT EXISTS `device_token` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    `name`             VARCHAR(64)          DEFAULT NULL COMMENT '备注名称',
    `token`            VARCHAR(64) NOT NULL COMMENT 'token明文',
    `status`           TINYINT     NOT NULL DEFAULT 1 COMMENT '状态:1启用 0禁用',
    `last_online_time` DATETIME             DEFAULT NULL COMMENT '最后在线时间',
    `create_time`      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`          TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除:0否 1是',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_token` (`token`),
    KEY `idx_status` (`status`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='设备接入令牌';

CREATE TABLE IF NOT EXISTS `device` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    `device_id`        VARCHAR(64) NOT NULL COMMENT '设备唯一标识(app上报)',
    `name`             VARCHAR(128)          DEFAULT NULL COMMENT '设备名称',
    `country`          VARCHAR(16)           DEFAULT NULL COMMENT '设备国家',
    `android_id`       VARCHAR(32)           DEFAULT NULL COMMENT 'ANDROID_ID设备指纹',
    `os_version`       VARCHAR(64)           DEFAULT NULL COMMENT '系统版本',
    `model`            VARCHAR(128)          DEFAULT NULL COMMENT '设备型号',
    `app_version`      VARCHAR(32)           DEFAULT NULL COMMENT 'App版本',
    `network`          VARCHAR(64)           DEFAULT NULL COMMENT '网络类型/运营商',
    `latitude`         DOUBLE                DEFAULT NULL COMMENT '纬度(登录上报)',
    `longitude`        DOUBLE                DEFAULT NULL COMMENT '经度(登录上报)',
    `last_token_id`    BIGINT                DEFAULT NULL COMMENT '最近使用的令牌ID',
    `last_online_time` DATETIME              DEFAULT NULL COMMENT '最后在线时间',
    `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间(首次注册)',
    `update_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`          TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除:0否 1是',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_device_id` (`device_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='注册设备';

-- 已有部署升级时执行(CREATE TABLE IF NOT EXISTS 不会为存量表补列):
-- ALTER TABLE `device`
--     ADD COLUMN `android_id`  VARCHAR(32)  DEFAULT NULL COMMENT 'ANDROID_ID设备指纹' AFTER `country`,
--     ADD COLUMN `os_version`  VARCHAR(64)  DEFAULT NULL COMMENT '系统版本' AFTER `android_id`,
--     ADD COLUMN `model`       VARCHAR(128) DEFAULT NULL COMMENT '设备型号' AFTER `os_version`,
--     ADD COLUMN `app_version` VARCHAR(32)  DEFAULT NULL COMMENT 'App版本' AFTER `model`,
--     ADD COLUMN `network`     VARCHAR(64)  DEFAULT NULL COMMENT '网络类型/运营商' AFTER `app_version`,
--     ADD COLUMN `latitude`    DOUBLE       DEFAULT NULL COMMENT '纬度(登录上报)' AFTER `network`,
--     ADD COLUMN `longitude`   DOUBLE       DEFAULT NULL COMMENT '经度(登录上报)' AFTER `latitude`;

CREATE TABLE IF NOT EXISTS `wecom_account` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `device_id`        VARCHAR(64)  NOT NULL COMMENT '设备唯一标识(与device表对应)',
    `account_name`     VARCHAR(128)          DEFAULT NULL COMMENT '企微账号昵称/备注',
    `status`           VARCHAR(16)  NOT NULL DEFAULT 'normal' COMMENT '状态:normal/paused/banned',
    `last_send_time`   DATETIME              DEFAULT NULL COMMENT '最近一次发送时间',
    `offline_count`    INT          NOT NULL DEFAULT 0 COMMENT '掉线累计次数',
    `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`          TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除:0否 1是',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_device_id` (`device_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='企微账号(设备绑定)';

CREATE TABLE IF NOT EXISTS `wecom_task` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `task_id`       VARCHAR(64)  NOT NULL COMMENT '任务唯一标识',
    `device_id`     VARCHAR(64)  NOT NULL COMMENT '目标设备',
    `op_type`       VARCHAR(32)  NOT NULL COMMENT '操作类型:send_text/chat_read/scan_unread',
    `receiver`      VARCHAR(128)          DEFAULT NULL COMMENT '收件对象(备注名/群名)',
    `receiver_type` VARCHAR(16)  NOT NULL DEFAULT 'contact' COMMENT '对象类型:contact/group',
    `content`       TEXT                  DEFAULT NULL COMMENT '发送内容(send_text)',
    `status`        VARCHAR(16)  NOT NULL DEFAULT 'QUEUED' COMMENT '状态:QUEUED/DISPATCHED/SENT/NOT_SENT/UNVERIFIED/REJECTED',
    `error`         VARCHAR(255)          DEFAULT NULL COMMENT '失败错误码/原因',
    `screenshot`    VARCHAR(255)          DEFAULT NULL COMMENT '证据截图文件名',
    `attempts`      INT          NOT NULL DEFAULT 0 COMMENT '尝试次数',
    `dispatch_time` DATETIME              DEFAULT NULL COMMENT '下发时间',
    `finish_time`   DATETIME              DEFAULT NULL COMMENT '完成时间',
    `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`       TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除:0否 1是',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_id` (`task_id`),
    KEY `idx_device_status` (`device_id`, `status`),
    KEY `idx_create_time` (`create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='企微自动化任务(三态闭环)';

CREATE TABLE IF NOT EXISTS `wecom_message` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `msg_key`        VARCHAR(64)  NOT NULL COMMENT '去重指纹:sha256(device+conversation+sender+content+时间桶)',
    `device_id`      VARCHAR(64)  NOT NULL COMMENT '采集设备',
    `conversation`   VARCHAR(128) NOT NULL COMMENT '会话对象(联系人备注名/群名)',
    `direction`      VARCHAR(8)   NOT NULL DEFAULT 'in' COMMENT '方向:in/out',
    `sender`         VARCHAR(128)          DEFAULT NULL COMMENT '发送者(群聊内昵称;单聊=会话对象)',
    `content`        TEXT         NOT NULL COMMENT '消息正文',
    `msg_type`       VARCHAR(16)  NOT NULL DEFAULT 'text' COMMENT '类型:text/image/link/other',
    `sent_at`        DATETIME              DEFAULT NULL COMMENT '气泡时间戳',
    `time_precision` VARCHAR(16)  NOT NULL DEFAULT 'none' COMMENT '时间精度:marker/none',
    `task_id`        VARCHAR(64)           DEFAULT NULL COMMENT '关联任务(send out时)',
    `source`         VARCHAR(16)  NOT NULL DEFAULT 'chat_read' COMMENT '采集来源:notification/scan',
    `rid`            BIGINT                DEFAULT NULL COMMENT '设备端消息库主键(db通道,媒体拉取定位)',
    `media_url`      VARCHAR(1024)         DEFAULT NULL COMMENT '媒体CDN地址(db通道)',
    `media_md5`      VARCHAR(64)           DEFAULT NULL COMMENT '媒体文件md5(缓存命中键)',
    `media_size`     BIGINT                DEFAULT NULL COMMENT '媒体字节数',
    `media_path`     VARCHAR(255)          DEFAULT NULL COMMENT 'back-paw落盘文件名(拉取后)',
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入库时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_msg_key` (`msg_key`),
    KEY `idx_device_conversation` (`device_id`, `conversation`, `sent_at`),
    KEY `idx_device_rid` (`device_id`, `rid`),
    KEY `idx_create_time` (`create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='企微消息记录(收+发全量正文)';

-- 已有部署升级时执行(存量 wecom_message 补媒体列):
-- ALTER TABLE `wecom_message`
--     ADD COLUMN `rid`        BIGINT       DEFAULT NULL COMMENT '设备端消息库主键(db通道,媒体拉取定位)' AFTER `source`,
--     ADD COLUMN `media_url`  VARCHAR(1024) DEFAULT NULL COMMENT '媒体CDN地址(db通道)' AFTER `rid`,
--     ADD COLUMN `media_md5`  VARCHAR(64)  DEFAULT NULL COMMENT '媒体文件md5(缓存命中键)' AFTER `media_url`,
--     ADD COLUMN `media_size` BIGINT       DEFAULT NULL COMMENT '媒体字节数' AFTER `media_md5`,
--     ADD COLUMN `media_path` VARCHAR(255) DEFAULT NULL COMMENT 'back-paw落盘文件名(拉取后)' AFTER `media_size`,
--     ADD KEY `idx_device_rid` (`device_id`, `rid`);

CREATE TABLE IF NOT EXISTS `wecom_contact` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `device_id`   VARCHAR(64)  NOT NULL COMMENT '采集设备',
    `profile`     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '企微账号 profile 目录名',
    `unionid`     VARCHAR(128)          DEFAULT NULL COMMENT '企微侧用户唯一标识(启发式提取)',
    `name`        VARCHAR(128)          DEFAULT NULL COMMENT '联系人名称(启发式提取)',
    `avatar`      VARCHAR(512)          DEFAULT NULL COMMENT '头像 URL',
    `source`      VARCHAR(16)  NOT NULL DEFAULT 'heuristic' COMMENT '提取方式:heuristic/parsed',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入库时间',
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_device_profile_unionid` (`device_id`, `profile`, `unionid`),
    KEY `idx_profile_name` (`device_id`, `profile`, `name`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='企微联系人(DB解密通道)';
