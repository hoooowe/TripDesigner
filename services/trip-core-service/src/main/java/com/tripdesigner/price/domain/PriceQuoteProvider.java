package com.tripdesigner.price.domain;

import java.util.Optional;

/**
 * 价格供应商扩展点。外部航班、铁路或酒店 API 只需实现本接口，业务层不依赖供应商 DTO。
 */
public interface PriceQuoteProvider {

    boolean supports(MonitorType monitorType);

    Optional<PriceQuote> findLowestPrice(PriceQuoteQuery query);

    /** 本地模拟源只在所有真实来源都没有报价时使用。 */
    default boolean fallbackOnly() {
        return false;
    }
}
