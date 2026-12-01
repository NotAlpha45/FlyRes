package com.flyres.domain.promotion;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Objects;

/** A promotion shown to one customer as part of a month's final offer set. */
public record PromotionDelivery(long id, long promotionId, long customerId, YearMonth deliveryMonth,
                                LocalDateTime deliveredAt) {
    public PromotionDelivery {
        Objects.requireNonNull(deliveryMonth, "deliveryMonth");
        Objects.requireNonNull(deliveredAt, "deliveredAt");
    }
}
