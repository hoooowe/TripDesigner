package com.tripdesigner.xiaohongshu.api.dto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class XiaohongshuSearchRequestTest {

    @Test
    void builder_uses_default_limit_when_not_specified() {
        XiaohongshuSearchRequest request = XiaohongshuSearchRequest.builder()
                .keyword("杭州旅行")
                .build();

        assertEquals(5, request.getLimit());
    }

    @Test
    void builder_preserves_explicit_limit() {
        XiaohongshuSearchRequest request = XiaohongshuSearchRequest.builder()
                .keyword("杭州旅行")
                .limit(10)
                .build();

        assertEquals(10, request.getLimit());
    }
}
