package com.eglepaw.back.gateway;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.eglepaw.back.entity.DeviceToken;
import com.eglepaw.back.mapper.DeviceTokenMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * 握手拦截: 校验 Bearer token, 读取设备 header, 拒绝无效令牌。
 */
@Component
public class DeviceHandshakeInterceptor implements HandshakeInterceptor {

    private final DeviceTokenMapper deviceTokenMapper;

    public DeviceHandshakeInterceptor(DeviceTokenMapper deviceTokenMapper) {
        this.deviceTokenMapper = deviceTokenMapper;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                    WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String token = extractBearerToken(request);
        String deviceId = firstHeader(request, "X-Device-ID");
        if (token == null || deviceId == null || deviceId.isBlank()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        DeviceToken deviceToken = deviceTokenMapper.selectOne(new LambdaQueryWrapper<DeviceToken>()
                .eq(DeviceToken::getToken, token)
                .eq(DeviceToken::getStatus, 1)
                .last("LIMIT 1"));
        if (deviceToken == null) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        attributes.put("tokenId", deviceToken.getId());
        attributes.put("deviceId", deviceId);
        attributes.put("deviceName", firstHeader(request, "X-Device-Name"));
        attributes.put("country", firstHeader(request, "X-Device-Country"));
        attributes.put("androidId", firstHeader(request, "X-Device-Android-ID"));
        attributes.put("osVersion", firstHeader(request, "X-Device-OS"));
        attributes.put("model", firstHeader(request, "X-Device-Model"));
        attributes.put("appVersion", firstHeader(request, "X-Device-App-Version"));
        attributes.put("network", firstHeader(request, "X-Device-Network"));
        double[] latLng = parseLatLng(firstHeader(request, "X-Device-Location"));
        attributes.put("latitude", latLng == null ? null : latLng[0]);
        attributes.put("longitude", latLng == null ? null : latLng[1]);
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
    }

    /** 解析 "lat,lng" 形式的位置头, 非法格式返回 null。 */
    private double[] parseLatLng(String value) {
        if (value == null) return null;
        String[] parts = value.split(",", -1);
        if (parts.length != 2) return null;
        try {
            double lat = Double.parseDouble(parts[0].trim());
            double lng = Double.parseDouble(parts[1].trim());
            if (Math.abs(lat) > 90d || Math.abs(lng) > 180d) return null;
            return new double[]{lat, lng};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String extractBearerToken(ServerHttpRequest request) {
        String authorization = firstHeader(request, "Authorization");
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String token = authorization.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    private String firstHeader(ServerHttpRequest request, String name) {
        var values = request.getHeaders().get(name);
        if (values == null || values.isEmpty()) {
            return null;
        }
        String value = values.get(0);
        return (value == null || value.isBlank()) ? null : value;
    }
}
