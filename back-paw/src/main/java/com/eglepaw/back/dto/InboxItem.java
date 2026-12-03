package com.eglepaw.back.dto;

import com.eglepaw.back.entity.WecomMessage;

import java.time.LocalDateTime;

public record InboxItem(
        Long id,
        String msgKey,
        String deviceId,
        String conversation,
        String direction,
        String sender,
        String content,
        String msgType,
        LocalDateTime sentAt,
        String timePrecision,
        String taskId,
        String source,
        Long rid,
        String mediaUrl,
        String mediaMd5,
        Long mediaSize,
        String mediaPath,
        LocalDateTime createTime) {

    public static InboxItem of(WecomMessage m) {
        return new InboxItem(m.getId(), m.getMsgKey(), m.getDeviceId(), m.getConversation(),
                m.getDirection(), m.getSender(), m.getContent(), m.getMsgType(),
                m.getSentAt(), m.getTimePrecision(), m.getTaskId(), m.getSource(),
                m.getRid(), m.getMediaUrl(), m.getMediaMd5(), m.getMediaSize(), m.getMediaPath(),
                m.getCreateTime());
    }
}
