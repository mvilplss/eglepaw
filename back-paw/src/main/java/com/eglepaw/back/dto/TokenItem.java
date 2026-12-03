package com.eglepaw.back.dto;

import java.time.LocalDateTime;

public record TokenItem(
        Long id,
        String name,
        String token,
        Integer status,
        LocalDateTime lastOnlineTime,
        LocalDateTime createTime,
        String onlineDeviceId,
        String onlineDeviceName) {
}
