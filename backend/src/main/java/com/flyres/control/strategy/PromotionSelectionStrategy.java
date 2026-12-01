package com.flyres.control.strategy;

import com.flyres.domain.promotion.Promotion;
import java.util.List;

/** Selects at most {@code max} distinct promotions from a candidate set. */
public interface PromotionSelectionStrategy {
    List<Promotion> select(List<Promotion> candidates, int max);
}
