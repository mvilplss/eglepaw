package com.eglepaw.back.config;

import com.eglepaw.back.gateway.DeviceHandshakeInterceptor;
import com.eglepaw.back.gateway.DeviceWebSocketHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final DeviceWebSocketHandler deviceWebSocketHandler;
    private final DeviceHandshakeInterceptor deviceHandshakeInterceptor;

    public WebSocketConfig(DeviceWebSocketHandler deviceWebSocketHandler,
                           DeviceHandshakeInterceptor deviceHandshakeInterceptor) {
        this.deviceWebSocketHandler = deviceWebSocketHandler;
        this.deviceHandshakeInterceptor = deviceHandshakeInterceptor;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(deviceWebSocketHandler, "/v1/providers/personal/join")
                .addInterceptors(deviceHandshakeInterceptor)
                .setAllowedOrigins("*");
    }

    /**
     * 连接空闲超时: app-paw 客户端每30秒自动发协议层 ping(java_websocket connectionLostTimeout),
     * 设备存活时入站数据会持续刷新 idle 计时; 设备异常断开(半开连接)后无入站数据,
     * 120秒(4个心跳周期余量)后由容器自动关闭连接, 触发 afterConnectionClosed 清理在线状态。
     */
    @Bean
    public ServletServerContainerFactoryBean createWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxSessionIdleTimeout(120_000L);
        // state/screenshot 等响应以单条文本帧回传(实测 state≈32KB, 截图 base64 可达数 MB),
        // 默认 8KB 缓冲会使设备发来的大响应触发 1009 关闭连接; 放宽到 8MB。
        container.setMaxTextMessageBufferSize(8 * 1024 * 1024);
        container.setMaxBinaryMessageBufferSize(8 * 1024 * 1024);
        return container;
    }
}
