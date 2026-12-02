package com.flyres.domain.promotion;

import java.util.Objects;

/** A promotion together with the number of customers who have received it. */
public record PromotionOverview(Promotion promotion, int deliveryCount) {
    public PromotionOverview {
        Objects.requireNonNull(promotion, "promotion");
        if (deliveryCount < 0) {
            throw new IllegalArgumentException("deliveryCount must not be negative");
        }
    }
}
