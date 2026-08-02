package com.tripdesigner.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class RequestIdGlobalFilterTest {

    private final RequestIdGlobalFilter filter = new RequestIdGlobalFilter();

    @Test
    void generatesAndPropagatesRequestId() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/trips").build());
        AtomicReference<String> downstreamId = new AtomicReference<>();
        GatewayFilterChain chain = current -> {
            downstreamId.set(current.getRequest().getHeaders().getFirst(RequestIdGlobalFilter.REQUEST_ID_HEADER));
            return current.getResponse().setComplete();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(downstreamId.get()).isNotBlank();
        assertThat(exchange.getResponse().getHeaders().getFirst(RequestIdGlobalFilter.REQUEST_ID_HEADER))
                .isEqualTo(downstreamId.get());
        assertThat(exchange.getResponse().getHeaders().getFirst(RequestIdGlobalFilter.TRACE_ID_HEADER))
                .isEqualTo(downstreamId.get());
    }

    @Test
    void keepsIncomingRequestId() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/trips")
                .header(RequestIdGlobalFilter.REQUEST_ID_HEADER, "client-request-id")
                .build());
        AtomicReference<String> downstreamId = new AtomicReference<>();

        StepVerifier.create(filter.filter(exchange, current -> {
            downstreamId.set(current.getRequest().getHeaders()
                    .getFirst(RequestIdGlobalFilter.REQUEST_ID_HEADER));
            return Mono.empty();
        })).verifyComplete();

        assertThat(downstreamId.get()).isEqualTo("client-request-id");
    }
}
