package com.tripdesigner.price.domain;

import java.time.LocalDate;

/** 供应商无关的路线价格查询条件。 */
public record PriceQuoteQuery(
        String departure,
        String destination,
        MonitorType monitorType,
        TicketClass ticketClass,
        LocalDate travelStartDate,
        LocalDate travelEndDate) {
}
