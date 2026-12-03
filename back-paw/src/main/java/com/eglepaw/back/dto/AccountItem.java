package com.eglepaw.back.dto;

import com.eglepaw.back.entity.WecomAccount;

import java.time.LocalDateTime;

public record AccountItem(
        Long id,
        String deviceId,
        String accountName,
        String status,
        LocalDateTime lastSendTime,
        Integer offlineCount) {

    public static AccountItem of(WecomAccount a) {
        return new AccountItem(a.getId(), a.getDeviceId(), a.getAccountName(), a.getStatus(),
                a.getLastSendTime(), a.getOfflineCount());
    }
}
