package com.eglepaw.back.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.eglepaw.back.common.BusinessException;
import com.eglepaw.back.common.JwtUtil;
import com.eglepaw.back.dto.LoginRequest;
import com.eglepaw.back.dto.LoginResponse;
import com.eglepaw.back.entity.User;
import com.eglepaw.back.mapper.UserMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AuthService(UserMapper userMapper, JwtUtil jwtUtil) {
        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
    }

    public LoginResponse login(LoginRequest request) {
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, request.username())
                .last("LIMIT 1"));
        if (user == null || !passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new BusinessException(40100, "用户名或密码错误");
        }
        if (user.getStatus() != null && user.getStatus() != 1) {
            throw new BusinessException(40300, "账号已被禁用");
        }
        String token = jwtUtil.issue(user.getUsername(), user.getId());
        return new LoginResponse(token, user.getUsername(), user.getNickname());
    }

    public String encodePassword(String raw) {
        return passwordEncoder.encode(raw);
    }
}
