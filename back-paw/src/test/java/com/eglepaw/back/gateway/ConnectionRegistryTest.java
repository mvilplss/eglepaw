package com.eglepaw.back.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConnectionRegistryTest {

    private static WebSocketSession session(String deviceId) {
        WebSocketSession session = mock(WebSocketSession.class);
        Map<String, Object> attrs = new HashMap<>();
        attrs.put("deviceId", deviceId);
        when(session.getAttributes()).thenReturn(attrs);
        return session;
    }

    @Test
    void replacedConnectionCloseKeepsDeviceOnline() {
        ConnectionRegistry registry = new ConnectionRegistry();
        WebSocketSession old = session("device-a");
        WebSocketSession fresh = session("device-a");

        assertNull(registry.register(1L, "device-a", old));
        assertSame(old, registry.register(1L, "device-a", fresh));
        // 旧连接的关闭回调晚于新连接注册到达, 不应把设备误判为离线
        registry.unregister(1L, "device-a", old);

        assertTrue(registry.isDeviceOnline("device-a"));
    }

    @Test
    void liveConnectionCloseMarksDeviceOffline() {
        ConnectionRegistry registry = new ConnectionRegistry();
        WebSocketSession session = session("device-a");
        registry.register(1L, "device-a", session);

        registry.unregister(1L, "device-a", session);

        assertFalse(registry.isDeviceOnline("device-a"));
        assertNull(registry.onlineDeviceId(1L));
    }

    @Test
    void tokenMovingToAnotherDeviceCleansOldDeviceIndex() {
        ConnectionRegistry registry = new ConnectionRegistry();
        WebSocketSession old = session("device-a");
        WebSocketSession fresh = session("device-b");

        registry.register(1L, "device-a", old);
        assertSame(old, registry.register(1L, "device-b", fresh));
        // app 重装换了设备 ID, 同一令牌的旧连接关闭后旧设备索引不应残留
        registry.unregister(1L, "device-a", old);

        assertFalse(registry.isDeviceOnline("device-a"));
        assertTrue(registry.isDeviceOnline("device-b"));
    }
}
