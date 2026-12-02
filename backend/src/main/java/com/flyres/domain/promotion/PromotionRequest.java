package com.flyres.domain.promotion;

import java.time.YearMonth;

/** Content and target month supplied by the promotion form. */
public record PromotionRequest(String title, String description, YearMonth targetMonth, int discountPercent,
                               String originCode, String destinationCode) {
    public PromotionRequest(String title, String description, YearMonth targetMonth) {
        this(title, description, targetMonth, 0, null, null);
    }
}
