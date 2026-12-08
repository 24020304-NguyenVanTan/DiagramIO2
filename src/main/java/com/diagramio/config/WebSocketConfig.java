package com.diagramio.config;

import com.diagramio.api.collaboration.DiagramCollaborationWebSocketHandler;
import com.diagramio.domain.collaboration.CollaborationService;
import com.diagramio.domain.collaboration.CrdtUpdate;
import com.diagramio.domain.share.ShareService;
import com.diagramio.infrastructure.security.JwtTokenProvider;
import jakarta.websocket.server.ServerContainer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.ServletContextAware;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/** Đăng ký endpoint WebSocket {@code /api/v1/ws/diagrams/{diagramId}} cho cộng tác thời gian thực. */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final DiagramCollaborationWebSocketHandler collaborationHandler;
    private final CollaborationService collaborationService;
    private final JwtTokenProvider jwtTokenProvider;
    private final ShareService shareService;

    public WebSocketConfig(
            DiagramCollaborationWebSocketHandler collaborationHandler,
            CollaborationService collaborationService,
            JwtTokenProvider jwtTokenProvider,
            ShareService shareService) {
        this.collaborationHandler = collaborationHandler;
        this.collaborationService = collaborationService;
        this.jwtTokenProvider = jwtTokenProvider;
        this.shareService = shareService;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(collaborationHandler, "/api/v1/ws/diagrams/*")
                .addInterceptors(new CollaborationHandshakeInterceptor(
                        collaborationService, jwtTokenProvider, shareService))
                .setAllowedOriginPatterns("*");
    }

    /**
     * Cấu hình giới hạn khung WebSocket khi chạy trên Servlet container thật; bỏ qua an toàn
     * trong test dùng {@code MockServletContext}.
     */
    @Bean
    public ServletContextAware webSocketContainerConfigurer() {
        return servletContext -> {
            if (servletContext != null
                    && servletContext.getAttribute("jakarta.websocket.server.ServerContainer")
                    instanceof ServerContainer container) {
                container.setDefaultMaxBinaryMessageBufferSize(CrdtUpdate.MAX_PAYLOAD_BYTES + 64 * 1024);
                container.setDefaultMaxTextMessageBufferSize(256 * 1024);
            }
        };
    }
}

