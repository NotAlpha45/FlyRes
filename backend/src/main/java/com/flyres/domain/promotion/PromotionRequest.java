package com.flyres.domain.promotion;

import java.time.YearMonth;

/** Content and target month supplied by the promotion form. */
public record PromotionRequest(String title, String description, YearMonth targetMonth) {
}
