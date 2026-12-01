package com.flyres.repository;

import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionRequest;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/** Persistence for promotions and their delivery history. */
public interface PromotionRepository {
    /** Lists promotions for {@code month}, or all promotions when it is null. */
    List<Promotion> findAll(YearMonth month);

    Optional<Promotion> findById(long id);

    Promotion insert(Promotion promotion);

    void update(long id, PromotionRequest request);

    void markArchived(long id);

    int countDeliveries(long promotionId);
}
