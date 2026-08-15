package com.tripdesigner.price.infrastructure.provider;

import com.tripdesigner.price.domain.MonitorType;
import com.tripdesigner.price.domain.PriceQuote;
import com.tripdesigner.price.domain.PriceQuoteProvider;
import com.tripdesigner.price.domain.PriceQuoteQuery;
import com.tripdesigner.price.domain.TrainTicketInfo;
import com.tripdesigner.price.domain.TrainTicketRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
@Order(100)
@RequiredArgsConstructor
public class TrainPriceQuoteProvider implements PriceQuoteProvider {

    private final TrainTicketRepository repository;

    @Override
    public boolean supports(MonitorType monitorType) {
        return monitorType == MonitorType.TRAIN;
    }

    @Override
    public Optional<PriceQuote> findLowestPrice(PriceQuoteQuery query) {
        List<TrainTicketInfo> tickets = repository.findByRouteAndDateRange(
                query.departure(), query.destination(), query.ticketClass(),
                query.travelStartDate(), query.travelEndDate());
        return tickets.stream()
                .map(TrainTicketInfo::getPrice)
                .filter(price -> price != null)
                .min(BigDecimal::compareTo)
                .map(price -> new PriceQuote(price, "train-inventory", tickets.size(), Instant.now()));
    }
}
