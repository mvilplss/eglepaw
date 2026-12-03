package com.eglepaw.back.config;

import com.eglepaw.back.common.JwtUtil;
import com.eglepaw.back.common.Result;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Configuration
public class JwtFilterConfig {

    private static final String LOGIN_PATH = "/api/admin/auth/login";

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> jwtFilter(JwtUtil jwtUtil, ObjectMapper objectMapper) {
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                if (LOGIN_PATH.equals(request.getRequestURI()) || request.getMethod().equals("OPTIONS")) {
                    chain.doFilter(request, response);
                    return;
                }
                String authorization = request.getHeader("Authorization");
                String username = null;
                if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
                    username = jwtUtil.parse(authorization.substring(7).trim());
                }
                if (username == null) {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding("UTF-8");
                    response.getWriter().write(objectMapper.writeValueAsString(
                            Result.error(40100, "未登录或登录已过期")));
                    return;
                }
                request.setAttribute("username", username);
                chain.doFilter(request, response);
            }
        });
        registration.addUrlPatterns("/api/admin/*");
        registration.setOrder(1);
        return registration;
    }
}
