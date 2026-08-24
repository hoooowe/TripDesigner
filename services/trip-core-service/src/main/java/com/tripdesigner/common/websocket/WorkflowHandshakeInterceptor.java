package com.tripdesigner.common.websocket;

import com.tripdesigner.ai.trip.workflow.WorkflowSession;
import com.tripdesigner.ai.trip.workflow.WorkflowSessionRepository;
import com.tripdesigner.common.security.JwtUtil;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

/** Authenticates workflow WebSocket handshakes and enforces session ownership. */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowHandshakeInterceptor implements HandshakeInterceptor {

    public static final String USER_ID_ATTRIBUTE = "workflowUserId";

    private final JwtUtil jwtUtil;
    private final WorkflowSessionRepository workflowSessionRepository;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        try {
            String token = resolveToken(request);
            if (!StringUtils.hasText(token)) {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }

            Claims claims = jwtUtil.parse(token);
            if (!"access".equals(claims.get("type"))) {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }

            Long userId = claims.get("uid", Long.class);
            Long sessionId = extractSessionId(request);
            WorkflowSession workflowSession = workflowSessionRepository.findById(sessionId).orElse(null);
            if (workflowSession == null || !userId.equals(workflowSession.getUserId())) {
                response.setStatusCode(HttpStatus.FORBIDDEN);
                return false;
            }

            attributes.put(USER_ID_ATTRIBUTE, userId);
            return true;
        } catch (Exception e) {
            log.debug("Rejected workflow WebSocket handshake: {}", e.getMessage());
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // No-op.
    }

    private String resolveToken(ServerHttpRequest request) {
        String authorization = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (StringUtils.hasText(authorization) && authorization.startsWith("Bearer ")) {
            return authorization.substring("Bearer ".length());
        }
        MultiValueMap<String, String> params = UriComponentsBuilder.fromUri(request.getURI())
                .build().getQueryParams();
        return params.getFirst("access_token");
    }

    private Long extractSessionId(ServerHttpRequest request) {
        String path = request.getURI().getPath();
        int slash = path.lastIndexOf('/');
        if (slash < 0 || slash == path.length() - 1) {
            throw new IllegalArgumentException("missing workflow session id");
        }
        return Long.valueOf(path.substring(slash + 1));
    }
}
