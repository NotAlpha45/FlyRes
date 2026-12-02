package com.flyres.domain.promotion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDateTime;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

class PromotionTest {
    @Test
    void archive_scheduledPromotion_changesStateAndCannotRepeat() {
        Promotion promotion = new Promotion(1, "Title", "Description", YearMonth.of(2030, 3),
                PromotionStatus.SCHEDULED, LocalDateTime.of(2030, 1, 1, 12, 0));

        promotion.archive();

        assertEquals(PromotionStatus.ARCHIVED, promotion.getStatus());
        assertThrows(IllegalStateException.class, promotion::archive);
    }

    @Test
    void withDetails_preservesIdentityAndCreationTime() {
        LocalDateTime created = LocalDateTime.of(2030, 1, 1, 12, 0);
        Promotion original = new Promotion(17, "Before", "Old", YearMonth.of(2030, 3),
                PromotionStatus.SCHEDULED, created);

        Promotion updated = original.withDetails("After", "New", YearMonth.of(2030, 4));

        assertEquals(17, updated.getId());
        assertEquals("After", updated.getTitle());
        assertEquals("New", updated.getDescription());
        assertEquals(YearMonth.of(2030, 4), updated.getTargetMonth());
        assertEquals(created, updated.getCreatedAt());
    }
}
