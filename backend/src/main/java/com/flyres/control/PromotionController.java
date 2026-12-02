package com.flyres.control;

import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.validation.ValidationErrors;
import com.flyres.data.TransactionRunner;
import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionOverview;
import com.flyres.domain.promotion.PromotionRequest;
import com.flyres.domain.promotion.PromotionStatus;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.repository.PromotionRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/** Admin control for creating, scheduling, editing and archiving monthly promotions. */
public final class PromotionController {
    public static final String TITLE = "title";
    public static final String DESCRIPTION = "description";
    public static final String TARGET_MONTH = "targetMonth";
    public static final String PROMOTION_NOT_FOUND = "This promotion was not found.";
    public static final String DELIVERED_EDIT_MESSAGE = "Customers have already seen this promotion, so it can't be changed.";
    public static final String ARCHIVED_EDIT_MESSAGE = "Archived promotions can't be changed.";

    public static final int TITLE_MAX_LENGTH = 80;
    public static final int DESCRIPTION_MAX_LENGTH = 500;

    private final PromotionRepository promotions;
    private final TransactionRunner transactions;
    private final Clock clock;
    private final Random random;

    /** The random source is retained for the customer delivery selector added in FLY-22. */
    public PromotionController(PromotionRepository promotions, TransactionRunner transactions, Clock clock,
                               Random random) {
        this.promotions = Objects.requireNonNull(promotions);
        this.transactions = Objects.requireNonNull(transactions);
        this.clock = Objects.requireNonNull(clock);
        this.random = Objects.requireNonNull(random);
    }

    /** Lists all promotions, or only those targeting {@code month}, with delivery counts. */
    public List<PromotionOverview> listPromotions(User actor, YearMonth month) {
        Access.require(actor, "manage promotions", Role.ADMIN);
        return promotions.findAll(month).stream()
                .map(promotion -> new PromotionOverview(promotion, promotions.countDeliveries(promotion.getId())))
                .toList();
    }

    /** Creates a scheduled promotion for the current or a future month. */
    public Promotion createPromotion(User actor, PromotionRequest request) {
        Access.require(actor, "manage promotions", Role.ADMIN);
        Objects.requireNonNull(request, "request");
        PromotionRequest valid = validate(request);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        return transactions.inTransaction(() -> promotions.insert(Promotion.scheduled(valid.title(),
                valid.description(), valid.targetMonth(), now)));
    }

    /** Updates a scheduled promotion before any customer has received it. */
    public Promotion updatePromotion(User actor, long id, PromotionRequest request) {
        Access.require(actor, "manage promotions", Role.ADMIN);
        Objects.requireNonNull(request, "request");
        return transactions.inTransaction(() -> {
            Promotion current = findPromotion(id);
            if (current.getStatus() != PromotionStatus.SCHEDULED) {
                throw new BookingException(ARCHIVED_EDIT_MESSAGE);
            }
            if (promotions.countDeliveries(id) > 0) {
                throw new BookingException(DELIVERED_EDIT_MESSAGE);
            }
            PromotionRequest valid = validate(request);
            promotions.update(id, valid);
            return current.withDetails(valid.title(), valid.description(), valid.targetMonth());
        });
    }

    /** Archives a promotion without removing its delivery history. */
    public void archivePromotion(User actor, long id) {
        Access.require(actor, "manage promotions", Role.ADMIN);
        transactions.inTransaction(() -> {
            Promotion promotion = findPromotion(id);
            if (promotion.getStatus() == PromotionStatus.ARCHIVED) {
                throw new BookingException("This promotion is already archived.");
            }
            promotion.archive();
            promotions.markArchived(id);
        });
    }

    private Promotion findPromotion(long id) {
        return promotions.findById(id).orElseThrow(() -> new NotFoundException(PROMOTION_NOT_FOUND));
    }

    private PromotionRequest validate(PromotionRequest request) {
        ValidationErrors errors = new ValidationErrors();
        String title = request.title() == null ? "" : request.title().strip();
        String description = request.description() == null ? "" : request.description().strip();
        if (title.isEmpty()) {
            errors.add(TITLE, "Enter a title.");
        } else if (title.length() > TITLE_MAX_LENGTH) {
            errors.add(TITLE, "Use 80 characters or fewer.");
        }
        if (description.isEmpty()) {
            errors.add(DESCRIPTION, "Enter a description.");
        } else if (description.length() > DESCRIPTION_MAX_LENGTH) {
            errors.add(DESCRIPTION, "Use 500 characters or fewer.");
        }
        YearMonth targetMonth = request.targetMonth();
        if (targetMonth == null) {
            errors.add(TARGET_MONTH, "Choose a target month.");
        } else if (targetMonth.isBefore(YearMonth.now(clock))) {
            errors.add(TARGET_MONTH, "Choose the current month or a future month.");
        }
        errors.throwIfAny();
        return new PromotionRequest(title, description, targetMonth);
    }
}
