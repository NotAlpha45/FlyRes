package com.flyres.control;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.validation.ValidationErrors;
import com.flyres.control.strategy.PromotionSelectionStrategy;
import com.flyres.data.TransactionRunner;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionDelivery;
import com.flyres.domain.promotion.PromotionOverview;
import com.flyres.domain.promotion.PromotionRequest;
import com.flyres.domain.promotion.PromotionStatus;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.repository.AirportRepository;
import com.flyres.repository.PromotionRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Controls administrator promotion management and customer monthly promotion delivery. */
public final class PromotionController {
    public static final String TITLE = "title";
    public static final String DESCRIPTION = "description";
    public static final String TARGET_MONTH = "targetMonth";
    public static final String DISCOUNT = "discountPercent";
    public static final String ORIGIN = "originCode";
    public static final String DESTINATION = "destinationCode";
    public static final String PROMOTION_NOT_FOUND = "This promotion was not found.";
    public static final String DELIVERED_EDIT_MESSAGE = "Customers have already seen this promotion, so it can't be changed.";
    public static final String ARCHIVED_EDIT_MESSAGE = "Archived promotions can't be changed.";
    public static final String OFFER_UNAVAILABLE = "That offer is no longer available for this flight.";
    /** At most this many promotions are delivered to one customer in one month. */
    public static final int OFFERS_PER_MONTH = 3;
    public static final int MAX_DISCOUNT_PERCENT = 90;

    public static final int TITLE_MAX_LENGTH = 80;
    public static final int DESCRIPTION_MAX_LENGTH = 500;

    private final PromotionRepository promotions;
    private final AirportRepository airports;
    private final TransactionRunner transactions;
    private final Clock clock;
    private final PromotionSelectionStrategy selector;

    public PromotionController(PromotionRepository promotions, AirportRepository airports,
                               TransactionRunner transactions, Clock clock, PromotionSelectionStrategy selector) {
        this.promotions = Objects.requireNonNull(promotions);
        this.airports = Objects.requireNonNull(airports);
        this.transactions = Objects.requireNonNull(transactions);
        this.clock = Objects.requireNonNull(clock);
        this.selector = Objects.requireNonNull(selector);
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
                valid.description(), valid.targetMonth(), now, valid.discountPercent(), valid.originCode(),
                valid.destinationCode())));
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
            return current.withDetails(valid);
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

    /** Selects and records up to three scheduled promotions once per customer and calendar month. */
    public List<Promotion> getPromotionsForLogin(User actor) {
        Access.require(actor, "receive promotions", Role.CUSTOMER);
        YearMonth month = YearMonth.now(clock);
        return transactions.inTransaction(() -> {
            if (promotions.existsForCustomerAndMonth(actor.getId(), month)) {
                return List.of();
            }
            List<Promotion> candidates = promotions.findScheduledForMonth(month);
            if (candidates.isEmpty()) {
                return List.of();
            }
            List<Promotion> selected = selector.select(candidates, OFFERS_PER_MONTH);
            if (selected.isEmpty()) {
                return List.of();
            }
            LocalDateTime deliveredAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
            for (Promotion promotion : selected) {
                promotions.insert(new PromotionDelivery(0, promotion.getId(), actor.getId(), month, deliveredAt));
            }
            return selected;
        });
    }

    /** Returns this customer's delivered, non-archived offers for the current month. */
    public List<Promotion> listMyPromotions(User actor) {
        Access.require(actor, "view your promotions", Role.CUSTOMER);
        return promotions.findDeliveredPromotions(actor.getId(), YearMonth.now(clock));
    }

    /**
     * The discounts delivered to {@code customerId} this month that apply to {@code flight}, largest first. A
     * customer sees only their own; an agent sees those of the customer they are booking for.
     */
    public List<Promotion> listApplicablePromotions(User actor, long customerId, Flight flight) {
        Access.require(actor, "apply a promotion", Role.CUSTOMER, Role.AGENT);
        if (actor.hasRole(Role.CUSTOMER) && actor.getId() != customerId) {
            throw new AccessDeniedException("You can only use your own offers.");
        }
        return applicableTo(customerId, Objects.requireNonNull(flight, "flight"));
    }

    /**
     * The fare after applying offer {@code promotionId} to {@code flight} for {@code customerId}. Called by the booking
     * control inside its transaction, after it has checked access; throws {@link BookingException} when the offer was
     * not delivered to that customer this month, is archived, or doesn't cover the flight's route.
     */
    public long discountedFare(long customerId, Flight flight, long promotionId) {
        return applicableTo(customerId, flight).stream()
                .filter(promotion -> promotion.getId() == promotionId)
                .findFirst()
                .orElseThrow(() -> new BookingException(OFFER_UNAVAILABLE))
                .discountedPrice(flight.getPriceCents());
    }

    private List<Promotion> applicableTo(long customerId, Flight flight) {
        String origin = flight.getRoute().origin().code();
        String destination = flight.getRoute().destination().code();
        return promotions.findDeliveredPromotions(customerId, YearMonth.now(clock)).stream()
                .filter(promotion -> promotion.appliesTo(origin, destination))
                .sorted(Comparator.comparingInt(Promotion::getDiscountPercent).reversed())
                .toList();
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
        int discount = request.discountPercent();
        String origin = normalizeAirport(request.originCode());
        String destination = normalizeAirport(request.destinationCode());
        if (discount < 0 || discount > MAX_DISCOUNT_PERCENT) {
            errors.add(DISCOUNT, "Enter a discount from 0% to 90%.");
        } else if (discount == 0 && (origin != null || destination != null)) {
            errors.add(DISCOUNT, "Set a discount to limit it to a route.");
        }
        checkAirport(errors, ORIGIN, origin);
        checkAirport(errors, DESTINATION, destination);
        if (origin == null && destination != null) {
            errors.add(ORIGIN, "Enter both airports, or leave both blank for any route.");
        } else if (origin != null && destination == null) {
            errors.add(DESTINATION, "Enter both airports, or leave both blank for any route.");
        } else if (origin != null && origin.equals(destination) && !errors.has(DESTINATION)) {
            errors.add(DESTINATION, "Choose a destination different from the origin.");
        }
        errors.throwIfAny();
        return new PromotionRequest(title, description, targetMonth, discount, origin, destination);
    }

    /** Adds an error under {@code field} unless {@code code} is blank or a seeded airport's code. */
    private void checkAirport(ValidationErrors errors, String field, String code) {
        if (code == null) {
            return;
        }
        if (!code.matches("[A-Z]{3}")) {
            errors.add(field, "Use a three-letter airport code, such as YYC.");
        } else if (airports.findByCode(code).isEmpty()) {
            errors.add(field, "FlyRes doesn't fly to " + code + ".");
        }
    }

    private static String normalizeAirport(String code) {
        return code == null || code.isBlank() ? null : code.strip().toUpperCase(Locale.ROOT);
    }
}
