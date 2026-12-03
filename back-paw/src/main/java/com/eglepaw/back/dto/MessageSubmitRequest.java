package com.eglepaw.back.dto;

import jakarta.validation.constraints.NotBlank;

/** 发送消息请求: 寻址键为备注名(联系人)/群名(客户群)精确匹配, 宁拒不发错。 */
public record MessageSubmitRequest(
        @NotBlank String deviceId,
        @NotBlank String receiver,
        String receiverType,
        @NotBlank String content) {
}
