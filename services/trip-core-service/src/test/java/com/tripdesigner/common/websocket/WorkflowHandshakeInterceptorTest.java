package com.tripdesigner.common.websocket;

import com.tripdesigner.ai.trip.workflow.WorkflowSession;
import com.tripdesigner.ai.trip.workflow.WorkflowSessionRepository;
import com.tripdesigner.common.security.JwtProperties;
import com.tripdesigner.common.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;

import java.net.URI;
import java.util.HashMap;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkflowHandshakeInterceptorTest {

    private WorkflowSessionRepository repository;
    private WorkflowHandshakeInterceptor interceptor;
    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret("websocket-test-secret-that-is-at-least-thirty-two-bytes-long");
        properties.setAccessTtlMinutes(10);
        properties.setRefreshTtlDays(1);
        jwtUtil = new JwtUtil(properties);
        repository = mock(WorkflowSessionRepository.class);
        interceptor = new WorkflowHandshakeInterceptor(jwtUtil, repository);
    }

    @Test
    void acceptsAccessTokenOnlyForOwnedWorkflow() {
        ServerHttpRequest request = request("/ws/workflow/42?access_token=" + jwtUtil.generateAccessToken(7L, "a@b.com"));
        ServerHttpResponse response = mock(ServerHttpResponse.class);
        when(repository.findById(42L)).thenReturn(Optional.of(
                WorkflowSession.builder().id(42L).userId(7L).build()));
        var attributes = new HashMap<String, Object>();

        assertTrue(interceptor.beforeHandshake(request, response, mock(org.springframework.web.socket.WebSocketHandler.class), attributes));
        assertEquals(7L, attributes.get(WorkflowHandshakeInterceptor.USER_ID_ATTRIBUTE));
    }

    @Test
    void rejectsTokenForAnotherUsersWorkflow() {
        ServerHttpRequest request = request("/ws/workflow/42?access_token=" + jwtUtil.generateAccessToken(8L, "x@y.com"));
        ServerHttpResponse response = mock(ServerHttpResponse.class);
        when(repository.findById(42L)).thenReturn(Optional.of(
                WorkflowSession.builder().id(42L).userId(7L).build()));

        assertFalse(interceptor.beforeHandshake(request, response, mock(org.springframework.web.socket.WebSocketHandler.class), new HashMap<>()));
        verify(response).setStatusCode(HttpStatus.FORBIDDEN);
    }

    private ServerHttpRequest request(String uri) {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        when(request.getURI()).thenReturn(URI.create(uri));
        when(request.getHeaders()).thenReturn(new HttpHeaders());
        return request;
    }
}
