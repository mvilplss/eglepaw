package com.eglepaw.back.controller;

import com.eglepaw.back.common.Result;
import com.eglepaw.back.dto.LoginRequest;
import com.eglepaw.back.dto.LoginResponse;
import com.eglepaw.back.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(authService.login(request));
    }

    @PostMapping("/logout")
    public Result<Void> logout() {
        // JWT 无状态, 登出由前端丢弃 token 即可
        return Result.ok();
    }
}
