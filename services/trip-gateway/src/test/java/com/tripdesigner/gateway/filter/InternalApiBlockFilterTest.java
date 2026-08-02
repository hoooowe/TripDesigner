package com.tripdesigner.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class InternalApiBlockFilterTest {

    private final InternalApiBlockFilter filter = new InternalApiBlockFilter();

    @Test
    void internalApi_isNotForwarded() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/internal/users/1").build());
        AtomicBoolean forwarded = new AtomicBoolean();

        StepVerifier.create(filter.filter(exchange, current -> {
                    forwarded.set(true);
                    return Mono.empty();
                }))
                .verifyComplete();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(forwarded).isFalse();
    }

    @Test
    void publicApi_isForwarded() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/trips").build());
        AtomicBoolean forwarded = new AtomicBoolean();

        StepVerifier.create(filter.filter(exchange, current -> {
                    forwarded.set(true);
                    return Mono.empty();
                }))
                .verifyComplete();

        assertThat(forwarded).isTrue();
    }
}
