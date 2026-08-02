package com.tripdesigner.gateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** 在入口统一生成请求 ID，并向下游和调用方透传。 */
@Component
public class RequestIdGlobalFilter implements GlobalFilter, Ordered {
    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String incoming = exchange.getRequest().getHeaders().getFirst(REQUEST_ID_HEADER);
        if (!StringUtils.hasText(incoming)) {
            incoming = exchange.getRequest().getHeaders().getFirst(TRACE_ID_HEADER);
        }
        String requestId = StringUtils.hasText(incoming) ? incoming : UUID.randomUUID().toString();
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.set(REQUEST_ID_HEADER, requestId);
                    headers.set(TRACE_ID_HEADER, requestId);
                })
                .build();
        exchange.getResponse().beforeCommit(() -> {
            // 使用 set 覆盖下游同名响应头，避免同一个 traceId 被重复返回。
            exchange.getResponse().getHeaders().set(REQUEST_ID_HEADER, requestId);
            exchange.getResponse().getHeaders().set(TRACE_ID_HEADER, requestId);
            return Mono.empty();
        });
        return chain.filter(exchange.mutate().request(request).build());
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
