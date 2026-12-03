package com.eglepaw.back.dto;

import java.time.LocalDateTime;

public record DeviceItem(
        Long id,
        String deviceId,
        String name,
        String country,
        String androidId,
        String osVersion,
        String model,
        String appVersion,
        String network,
        Double latitude,
        Double longitude,
        boolean online,
        LocalDateTime lastOnlineTime,
        LocalDateTime createTime) {
}
