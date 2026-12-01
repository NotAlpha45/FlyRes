package com.flyres.control.strategy;

import com.flyres.domain.promotion.Promotion;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/** Uniformly shuffles distinct promotion ids and returns the first {@code max}. */
public final class RandomPromotionSelector implements PromotionSelectionStrategy {
    private final Random random;

    public RandomPromotionSelector(Random random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    @Override
    public List<Promotion> select(List<Promotion> candidates, int max) {
        Objects.requireNonNull(candidates, "candidates");
        if (max < 0) {
            throw new IllegalArgumentException("max must not be negative");
        }
        Map<Long, Promotion> unique = new LinkedHashMap<>();
        for (Promotion promotion : candidates) {
            Objects.requireNonNull(promotion, "candidate promotion");
            unique.putIfAbsent(promotion.getId(), promotion);
        }
        List<Promotion> shuffled = new ArrayList<>(unique.values());
        java.util.Collections.shuffle(shuffled, random);
        return List.copyOf(shuffled.subList(0, Math.min(max, shuffled.size())));
    }
}
