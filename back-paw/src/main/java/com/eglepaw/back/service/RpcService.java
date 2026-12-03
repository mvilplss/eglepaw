package com.eglepaw.back.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.eglepaw.back.common.BusinessException;
import com.eglepaw.back.entity.Device;
import com.eglepaw.back.gateway.ConnectionRegistry;
import com.eglepaw.back.gateway.DeviceWebSocketHandler;
import com.eglepaw.back.mapper.DeviceMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.WebSocketSession;

import java.util.concurrent.TimeoutException;

/**
 * 管理端到设备的 JSON-RPC 转发: method/params 原样透传, 由设备端校验和执行。
 */
@Service
public class RpcService {

    private static final Logger log = LoggerFactory.getLogger(RpcService.class);
    private static final long RPC_TIMEOUT_MILLIS = 15_000L;

    private final ConnectionRegistry registry;
    private final DeviceWebSocketHandler handler;
    private final DeviceMapper deviceMapper;

    public RpcService(ConnectionRegistry registry, DeviceWebSocketHandler handler, DeviceMapper deviceMapper) {
        this.registry = registry;
        this.handler = handler;
        this.deviceMapper = deviceMapper;
    }

    public JsonNode dispatch(String deviceId, String method, JsonNode params) {
        Device device = deviceMapper.selectOne(new LambdaQueryWrapper<Device>()
                .eq(Device::getDeviceId, deviceId)
                .last("LIMIT 1"));
        if (device == null) {
            throw new BusinessException(404, "设备不存在");
        }
        WebSocketSession session = registry.sessionByDevice(deviceId);
        if (session == null) {
            throw new BusinessException(409, "设备不在线");
        }
        try {
            return handler.sendRpc(session, method, params, RPC_TIMEOUT_MILLIS);
        } catch (TimeoutException e) {
            throw new BusinessException(504, "设备响应超时");
        } catch (IllegalStateException e) {
            throw new BusinessException(409, "设备连接已断开");
        } catch (Exception e) {
            log.error("rpc dispatch failed: deviceId={}, method={}", deviceId, method, e);
            throw new BusinessException(502, "命令下发失败");
        }
    }
}
