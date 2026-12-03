package com.eglepaw.back.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;

public record RpcRequest(
        @NotBlank(message = "不能为空") String deviceId,
        @NotBlank(message = "不能为空") String method,
        JsonNode params) {
}
