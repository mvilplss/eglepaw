package com.eglepaw.back.gateway;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 在线连接注册表: 一个令牌同时只允许一条在线连接(后连的顶掉先连的), 在线状态仅存内存。
 */
@Component
public class ConnectionRegistry {

    private final Map<Long, WebSocketSession> byToken = new ConcurrentHashMap<>();
    private final Map<String, Set<Long>> deviceTokens = new ConcurrentHashMap<>();

    /**
     * 注册连接。若该令牌已有在线连接, 返回被顶掉的旧连接(由调用方负责关闭)。
     */
    public synchronized WebSocketSession register(long tokenId, String deviceId, WebSocketSession session) {
        WebSocketSession old = byToken.put(tokenId, session);
        deviceTokens.computeIfAbsent(deviceId, k -> ConcurrentHashMap.newKeySet()).add(tokenId);
        return old;
    }

    /**
     * 注销连接。若传入 session 已被同一设备的新连接顶替, 保留设备索引(避免重连后旧连接的关闭回调把设备误判为离线);
     * 若顶替连接属于其他设备(app 重装换了设备 ID), 仍清理旧设备的索引。
     */
    public synchronized void unregister(long tokenId, String deviceId, WebSocketSession session) {
        boolean wasLive = byToken.remove(tokenId, session);
        if (!wasLive && deviceId.equals(onlineDeviceId(tokenId))) {
            return;
        }
        Set<Long> tokens = deviceTokens.get(deviceId);
        if (tokens != null) {
            tokens.remove(tokenId);
            if (tokens.isEmpty()) {
                deviceTokens.remove(deviceId);
            }
        }
    }

    public boolean isDeviceOnline(String deviceId) {
        Set<Long> tokens = deviceTokens.get(deviceId);
        return tokens != null && !tokens.isEmpty();
    }

    /**
     * @return 设备当前在线连接; 同一设备多条连接时取任一可用连接, 不在线返回 null
     */
    public synchronized WebSocketSession sessionByDevice(String deviceId) {
        Set<Long> tokens = deviceTokens.get(deviceId);
        if (tokens == null || tokens.isEmpty()) {
            return null;
        }
        for (Long tokenId : tokens) {
            WebSocketSession session = byToken.get(tokenId);
            if (session != null && session.isOpen()) {
                return session;
            }
        }
        return null;
    }

    /**
     * @return 该令牌当前在线连接的 deviceId, 不在线返回 null
     */
    public synchronized String onlineDeviceId(long tokenId) {
        WebSocketSession session = byToken.get(tokenId);
        if (session == null) {
            return null;
        }
        Object deviceId = session.getAttributes().get("deviceId");
        return deviceId != null ? deviceId.toString() : null;
    }

    /**
     * 踢掉令牌的在线连接(禁用/删除令牌时使用)。
     */
    public synchronized List<WebSocketSession> kickByToken(long tokenId, CloseStatus reason) {
        List<WebSocketSession> kicked = new ArrayList<>();
        WebSocketSession session = byToken.remove(tokenId);
        if (session != null && session.isOpen()) {
            removeTokenFromDevice(session, tokenId);
            closeQuietly(session, reason);
            kicked.add(session);
        }
        return kicked;
    }

    /**
     * 踢掉设备的全部在线连接(删除设备时使用)。
     */
    public synchronized List<WebSocketSession> kickByDevice(String deviceId, CloseStatus reason) {
        List<WebSocketSession> kicked = new ArrayList<>();
        Set<Long> tokens = deviceTokens.remove(deviceId);
        if (tokens == null) {
            return kicked;
        }
        for (Long tokenId : tokens) {
            WebSocketSession session = byToken.remove(tokenId);
            if (session != null && session.isOpen()) {
                closeQuietly(session, reason);
                kicked.add(session);
            }
        }
        return kicked;
    }

    public synchronized Map<Long, String> onlineTokenToDevice() {
        Map<Long, String> snapshot = new HashMap<>();
        byToken.forEach((tokenId, session) -> {
            Object deviceId = session.getAttributes().get("deviceId");
            if (deviceId != null) {
                snapshot.put(tokenId, deviceId.toString());
            }
        });
        return snapshot;
    }

    private void removeTokenFromDevice(WebSocketSession session, long tokenId) {
        Object deviceId = session.getAttributes().get("deviceId");
        if (deviceId == null) {
            return;
        }
        Set<Long> tokens = deviceTokens.get(deviceId.toString());
        if (tokens != null) {
            tokens.remove(tokenId);
            if (tokens.isEmpty()) {
                deviceTokens.remove(deviceId.toString());
            }
        }
    }

    private void closeQuietly(WebSocketSession session, CloseStatus reason) {
        try {
            session.close(reason);
        } catch (Exception ignored) {
        }
    }
}
