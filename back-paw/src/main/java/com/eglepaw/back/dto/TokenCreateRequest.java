package com.eglepaw.back.dto;

import jakarta.validation.constraints.Size;

public record TokenCreateRequest(@Size(max = 64, message = "最长64个字符") String name) {
}
