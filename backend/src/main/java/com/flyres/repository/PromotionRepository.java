package com.flyres.repository;

import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionRequest;
import com.flyres.domain.promotion.PromotionDelivery;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/** Persistence for promotions and their delivery history. */
public interface PromotionRepository {
    /** Lists promotions for {@code month}, or all promotions when it is null. */
    List<Promotion> findAll(YearMonth month);

    /** Scheduled promotions targeting this exact month. */
    List<Promotion> findScheduledForMonth(YearMonth month);

    Optional<Promotion> findById(long id);

    Promotion insert(Promotion promotion);

    void update(long id, PromotionRequest request);

    void markArchived(long id);

    int countDeliveries(long promotionId);

    boolean existsForCustomerAndMonth(long customerId, YearMonth month);

    PromotionDelivery insert(PromotionDelivery delivery);

    /** Delivered promotions still scheduled and visible to the customer for that month. */
    List<Promotion> findDeliveredPromotions(long customerId, YearMonth month);
}
