package com.eglepaw.back.dto;

import com.eglepaw.back.entity.WecomTask;

import java.time.LocalDateTime;

public record TaskItem(
        String taskId,
        String deviceId,
        String opType,
        String receiver,
        String receiverType,
        String status,
        String error,
        String screenshot,
        Integer attempts,
        LocalDateTime dispatchTime,
        LocalDateTime finishTime,
        LocalDateTime createTime) {

    public static TaskItem of(WecomTask t) {
        return new TaskItem(t.getTaskId(), t.getDeviceId(), t.getOpType(), t.getReceiver(),
                t.getReceiverType(), t.getStatus(), t.getError(), t.getScreenshot(),
                t.getAttempts(), t.getDispatchTime(), t.getFinishTime(), t.getCreateTime());
    }
}
