package com.flyres.control.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionStatus;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class RandomPromotionSelectorTest {
    private static final List<Promotion> CANDIDATES = List.of(
            promotion(1), promotion(2), promotion(3), promotion(4));

    @Test
    void select_returnsAtMostThreeDistinctPromotionsForZeroThroughFourCandidates() {
        RandomPromotionSelector selector = new RandomPromotionSelector(new Random(5));

        for (int size = 0; size <= 4; size++) {
            List<Promotion> selected = selector.select(CANDIDATES.subList(0, size), 3);
            assertEquals(Math.min(3, size), selected.size());
            assertEquals(selected.size(), selected.stream().map(Promotion::getId).distinct().count());
        }
    }

    @Test
    void select_isDeterministicForSameSeed() {
        List<Long> first = new RandomPromotionSelector(new Random(23)).select(CANDIDATES, 3).stream()
                .map(Promotion::getId).toList();
        List<Long> second = new RandomPromotionSelector(new Random(23)).select(CANDIDATES, 3).stream()
                .map(Promotion::getId).toList();

        assertEquals(first, second);
    }

    @Test
    void select_rejectsNegativeLimit() {
        assertThrows(IllegalArgumentException.class,
                () -> new RandomPromotionSelector(new Random(1)).select(CANDIDATES, -1));
    }

    private static Promotion promotion(long id) {
        return new Promotion(id, "Title " + id, "Description", YearMonth.of(2030, 3), PromotionStatus.SCHEDULED,
                LocalDateTime.of(2030, 1, 1, 12, 0));
    }
}
