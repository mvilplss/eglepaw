package com.eglepaw.back.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 设备反向 WebSocket 处理器: 连接注册/顶替、设备 upsert、消息应答、管理端 RPC 转发。
 */
@Component
public class DeviceWebSocketHandler extends TextWebSocketHandler {

    public static final CloseStatus REPLACED = new CloseStatus(4000, "replaced by another connection");

    private static final Logger log = LoggerFactory.getLogger(DeviceWebSocketHandler.class);

    private final ConnectionRegistry registry;
    private final GatewayService gatewayService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 设备主动上报事件(如企微 op 结果/通知)的下游消费者(惰性解析, 避免与 RpcService 构成环) */
    private final org.springframework.beans.factory.ObjectProvider<WecomEventSink> eventSinks;

    /** 管理端下发的 RPC 请求, 等待设备按 id 应答 */
    private final Map<String, PendingRequest> pendingRequests = new ConcurrentHashMap<>();

    private record PendingRequest(WebSocketSession session, CompletableFuture<JsonNode> future) {
    }

    public DeviceWebSocketHandler(ConnectionRegistry registry, GatewayService gatewayService,
                                  org.springframework.beans.factory.ObjectProvider<WecomEventSink> eventSinks) {
        this.registry = registry;
        this.gatewayService = gatewayService;
        this.eventSinks = eventSinks;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Map<String, Object> attrs = session.getAttributes();
        long tokenId = (Long) attrs.get("tokenId");
        String deviceId = (String) attrs.get("deviceId");
        DeviceConnectInfo info = new DeviceConnectInfo(
                tokenId,
                deviceId,
                (String) attrs.get("deviceName"),
                (String) attrs.get("country"),
                (String) attrs.get("androidId"),
                (String) attrs.get("osVersion"),
                (String) attrs.get("model"),
                (String) attrs.get("appVersion"),
                (String) attrs.get("network"),
                (Double) attrs.get("latitude"),
                (Double) attrs.get("longitude")
        );

        gatewayService.onDeviceConnect(info);

        WebSocketSession replaced = registry.register(tokenId, deviceId, session);
        if (replaced != null) {
            log.info("token {} online connection replaced by device {}", tokenId, deviceId);
            try {
                replaced.close(REPLACED);
            } catch (Exception ignored) {
            }
        }
        log.info("device {} connected via token {}", deviceId, tokenId);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        JsonNode root;
        try {
            root = objectMapper.readTree(message.getPayload());
        } catch (Exception e) {
            return;
        }

        // 先匹配管理端 RPC 请求的应答
        JsonNode id = root.get("id");
        if (id != null && id.isValueNode()) {
            PendingRequest pending = pendingRequests.remove(id.asText());
            if (pending != null) {
                pending.future().complete(root);
                return;
            }
        }

        String method = root.path("method").asText("");

        if ("ping".equals(method)) {
            reply(session, id, "success", "pong", null);
            return;
        }
        if (id == null) {
            // 通知类消息(无 id): events/device 转发给订阅者, 其余忽略
            if ("events/device".equals(method)) {
                JsonNode params = root.path("params");
                String deviceId = (String) session.getAttributes().get("deviceId");
                for (WecomEventSink sink : eventSinks.orderedStream().toList()) {
                    try {
                        sink.onDeviceEvent(deviceId, params);
                    } catch (Exception e) {
                        log.error("event sink failed: deviceId={}", deviceId, e);
                    }
                }
            }
            return;
        }
        reply(session, id, "error", null, "method '" + method + "' is not supported");
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Map<String, Object> attrs = session.getAttributes();
        long tokenId = (Long) attrs.get("tokenId");
        String deviceId = (String) attrs.get("deviceId");
        registry.unregister(tokenId, deviceId, session);
        failPendingRequests(session, "device disconnected");
        gatewayService.onDeviceDisconnect(tokenId, deviceId);
        log.info("device {} disconnected via token {} ({})", deviceId, tokenId, status);
    }

    /**
     * 向在线设备下发 JSON-RPC 并等待应答。
     *
     * @throws TimeoutException 设备超时未应答
     */
    public JsonNode sendRpc(WebSocketSession session, String method, JsonNode params, long timeoutMillis)
            throws Exception {
        String id = UUID.randomUUID().toString();
        CompletableFuture<JsonNode> future = new CompletableFuture<>();
        pendingRequests.put(id, new PendingRequest(session, future));

        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        payload.put("id", id);
        payload.put("method", method);
        if (params != null && params.isObject()) {
            payload.set("params", params);
        } else {
            payload.putObject("params");
        }

        try {
            // 与 pong 应答共用同一把锁, 避免并发写同一 session
            synchronized (session) {
                session.sendMessage(new TextMessage(objectMapper.writeValueAsString(payload)));
            }
            return future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw e;
        } finally {
            pendingRequests.remove(id);
        }
    }

    private void failPendingRequests(WebSocketSession session, String reason) {
        Iterator<Map.Entry<String, PendingRequest>> it = pendingRequests.entrySet().iterator();
        while (it.hasNext()) {
            PendingRequest pending = it.next().getValue();
            if (pending.session() == session) {
                pending.future().completeExceptionally(new IllegalStateException(reason));
                it.remove();
            }
        }
    }

    private void reply(WebSocketSession session, JsonNode id, String status, String result, String error)
            throws Exception {
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        if (id != null) {
            payload.set("id", id);
        }
        payload.put("status", status);
        if (result != null) {
            payload.put("result", result);
        }
        if (error != null) {
            payload.put("error", error);
        }
        synchronized (session) {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(payload)));
        }
    }
}
