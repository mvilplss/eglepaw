package com.eglepaw.back.dto;

public record LoginResponse(String token, String username, String nickname) {
}
