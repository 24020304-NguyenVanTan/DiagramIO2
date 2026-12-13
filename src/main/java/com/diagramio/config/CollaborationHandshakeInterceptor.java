package com.diagramio.config;

import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_CALLER;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_DIAGRAM_ID;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_IDENTITY;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_SHARE_TOKEN;

import com.diagramio.domain.access.Caller;
import com.diagramio.domain.collaboration.CollaborationService;
import com.diagramio.domain.collaboration.CollaboratorIdentity;
import com.diagramio.domain.exception.DiagramNotFoundException;
import com.diagramio.domain.exception.ForbiddenException;
import com.diagramio.domain.exception.UnauthorizedException;
import com.diagramio.domain.share.ShareService;
import com.diagramio.infrastructure.security.JwtTokenProvider;
import com.diagramio.infrastructure.security.ShareTokenAuthenticationFilter;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Xác thực và kiểm tra quyền truy cập sơ đồ ngay ở bước HTTP handshake trước khi nâng cấp WebSocket.
 * Hỗ trợ cả header ({@code Authorization}, {@code X-Share-Token}) lẫn query param
 * ({@code ?token=...&shareToken=...}) để trình duyệt kết nối được bằng WebSocket API chuẩn.
 */
public class CollaborationHandshakeInterceptor implements HandshakeInterceptor {

    private final CollaborationService collaborationService;
    private final JwtTokenProvider jwtTokenProvider;
    private final ShareService shareService;

    public CollaborationHandshakeInterceptor(
            CollaborationService collaborationService,
            JwtTokenProvider jwtTokenProvider,
            ShareService shareService) {
        this.collaborationService = collaborationService;
        this.jwtTokenProvider = jwtTokenProvider;
        this.shareService = shareService;
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes) {
        UUID diagramId = extractDiagramId(request.getURI());
        if (diagramId == null) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }

        String rawShareToken = resolveRawShareToken(request);
        Caller caller = resolveCaller(request, rawShareToken);
        String clientId = UUID.randomUUID().toString();

        try {
            CollaboratorIdentity identity = collaborationService.join(diagramId, caller, clientId);
            attributes.put(ATTR_DIAGRAM_ID, diagramId);
            attributes.put(ATTR_CALLER, caller);
            attributes.put(ATTR_IDENTITY, identity);
            if (rawShareToken != null) {
                attributes.put(ATTR_SHARE_TOKEN, rawShareToken);
            }
            return true;
        } catch (DiagramNotFoundException e) {
            response.setStatusCode(HttpStatus.NOT_FOUND);
            return false;
        } catch (UnauthorizedException e) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        } catch (ForbiddenException e) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception) {
        // Không cần xử lý thêm sau handshake.
    }

    private Caller resolveCaller(ServerHttpRequest request, String rawShareToken) {
        Caller fromSecurityContext = callerFromSecurityContext();
        UUID userId = fromSecurityContext.userId();

        if (userId == null) {
            String queryJwt = queryParam(request.getURI(), "token");
            if (queryJwt != null && !queryJwt.isBlank()) {
                userId = jwtTokenProvider.parseUserId(queryJwt.trim()).orElse(null);
            }
        }

        if (fromSecurityContext.sharedDiagramId() != null) {
            return new Caller(userId, fromSecurityContext.sharedDiagramId(), fromSecurityContext.shareRole());
        }

        if (rawShareToken != null && !rawShareToken.isBlank()) {
            UUID finalUserId = userId;
            return shareService.resolveShareToken(rawShareToken.trim())
                    .map(share -> new Caller(finalUserId, share.sharedDiagramId(), share.shareRole()))
                    .orElseGet(() -> finalUserId != null ? Caller.user(finalUserId) : Caller.anonymous());
        }

        return userId != null ? Caller.user(userId) : Caller.anonymous();
    }

    private static String resolveRawShareToken(ServerHttpRequest request) {
        String headerToken = request.getHeaders().getFirst(ShareTokenAuthenticationFilter.HEADER);
        if (headerToken != null && !headerToken.isBlank()) {
            return headerToken.trim();
        }
        String queryToken = queryParam(request.getURI(), "shareToken");
        return (queryToken != null && !queryToken.isBlank()) ? queryToken.trim() : null;
    }

    private static Caller callerFromSecurityContext() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Caller caller) {
            return caller;
        }
        return Caller.anonymous();
    }

    private static UUID extractDiagramId(URI uri) {
        String path = uri.getPath();
        if (path == null) {
            return null;
        }
        String[] segments = path.split("/");
        if (segments.length == 0) {
            return null;
        }
        try {
            return UUID.fromString(segments[segments.length - 1]);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String queryParam(URI uri, String key) {
        String rawQuery = uri.getRawQuery();
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                if (key.equals(k)) {
                    return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                }
            }
        }
        return null;
    }
}

