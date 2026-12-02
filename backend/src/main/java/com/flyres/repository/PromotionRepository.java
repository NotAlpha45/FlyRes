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

    /** The promotion with {@code id}, if any. */
    Optional<Promotion> findById(long id);

    /** Saves a new SCHEDULED promotion and returns it with its generated id. */
    Promotion insert(Promotion promotion);

    /** Replaces a SCHEDULED promotion's title, description and target month. */
    void update(long id, PromotionRequest request);

    /** Marks promotion {@code id} ARCHIVED; its delivery rows are kept. */
    void markArchived(long id);

    /** How many customers have received promotion {@code id}. */
    int countDeliveries(long promotionId);
}
