package com.flyres.domain.promotion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

        Promotion updated = original.withDetails(new PromotionRequest("After", "New", YearMonth.of(2030, 4), 20, "YYC", "YVR"));

        assertEquals(17, updated.getId());
        assertEquals("After", updated.getTitle());
        assertEquals("New", updated.getDescription());
        assertEquals(YearMonth.of(2030, 4), updated.getTargetMonth());
        assertEquals(created, updated.getCreatedAt());
        assertEquals(20, updated.getDiscountPercent());
        assertEquals("YVR", updated.getDestinationCode());
    }

    @Test
    void appliesTo_routeDiscount_matchesEitherDirectionOnly() {
        Promotion offer = discount(15, "YYC", "YVR");

        assertTrue(offer.appliesTo("YYC", "YVR"));
        assertTrue(offer.appliesTo("YVR", "YYC"));
        assertFalse(offer.appliesTo("YYC", "YEG"));
    }

    @Test
    void appliesTo_anyRouteDiscountAndNewsOnly() {
        assertTrue(discount(10, null, null).appliesTo("YYZ", "YUL"));
        assertFalse(discount(0, null, null).appliesTo("YYZ", "YUL"));
    }

    @Test
    void discountedPrice_roundsDownToTheCentAndKeepsNewsOnlyFares() {
        assertEquals(13515, discount(15, null, null).discountedPrice(15900));
        assertEquals(1, discount(90, null, null).discountedPrice(1));
        assertEquals(15900, discount(0, null, null).discountedPrice(15900));
    }

    private static Promotion discount(int percent, String origin, String destination) {
        return new Promotion(1, "Offer", "Details", YearMonth.of(2030, 3), PromotionStatus.SCHEDULED,
                LocalDateTime.of(2030, 1, 1, 12, 0), percent, origin, destination);
    }
}
