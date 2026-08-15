package com.tripdesigner.price.domain;

import java.math.BigDecimal;
import java.time.Instant;

/** 单个报价来源返回的最低价格及其可审计元数据。 */
public record PriceQuote(BigDecimal price, String source, int candidateCount, Instant quotedAt) {
}
