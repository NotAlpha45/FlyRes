package com.flyres.domain.promotion;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Objects;

/** A monthly news item managed by administrators and optionally delivered to customers. */
public final class Promotion {

    private final long id;
    private final String title;
    private final String description;
    private final YearMonth targetMonth;
    private PromotionStatus status;
    private final LocalDateTime createdAt;
    private final int discountPercent;
    private final String originCode;
    private final String destinationCode;

    public Promotion(long id, String title, String description, YearMonth targetMonth, PromotionStatus status,
                     LocalDateTime createdAt) {
        this(id, title, description, targetMonth, status, createdAt, 0, null, null);
    }

    public Promotion(long id, String title, String description, YearMonth targetMonth, PromotionStatus status,
                     LocalDateTime createdAt, int discountPercent, String originCode, String destinationCode) {
        this.id = id;
        this.title = Objects.requireNonNull(title, "title");
        this.description = Objects.requireNonNull(description, "description");
        this.targetMonth = Objects.requireNonNull(targetMonth, "targetMonth");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.discountPercent = discountPercent;
        this.originCode = originCode;
        this.destinationCode = destinationCode;
    }

    /** Creates a new, unsaved scheduled promotion. */
    public static Promotion scheduled(String title, String description, YearMonth targetMonth, LocalDateTime createdAt) {
        return new Promotion(0, title, description, targetMonth, PromotionStatus.SCHEDULED, createdAt);
    }

    public static Promotion scheduled(String title, String description, YearMonth targetMonth, LocalDateTime createdAt,
                                      int discountPercent, String originCode, String destinationCode) {
        return new Promotion(0, title, description, targetMonth, PromotionStatus.SCHEDULED, createdAt,
                discountPercent, originCode, destinationCode);
    }

    /** SCHEDULED → ARCHIVED. */
    public void archive() {
        if (status == PromotionStatus.ARCHIVED) {
            throw new IllegalStateException("This promotion is already archived.");
        }
        status = PromotionStatus.ARCHIVED;
    }

    /** Returns the same promotion identity and creation time with the edited content and discount rule. */
    public Promotion withDetails(PromotionRequest details) {
        if (status != PromotionStatus.SCHEDULED) {
            throw new IllegalStateException("Only scheduled promotions can be changed.");
        }
        return new Promotion(id, details.title(), details.description(), details.targetMonth(), status, createdAt,
                details.discountPercent(), details.originCode(), details.destinationCode());
    }

    public long getId() { return id; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public YearMonth getTargetMonth() { return targetMonth; }
    public int getDiscountPercent() { return discountPercent; }
    public String getOriginCode() { return originCode; }
    public String getDestinationCode() { return destinationCode; }

    /** True for a discount that covers this route in either direction; an informational promotion never applies. */
    public boolean appliesTo(String origin, String destination) {
        if (discountPercent <= 0) {
            return false;
        }
        if (originCode == null || destinationCode == null) {
            return true;
        }
        return (originCode.equalsIgnoreCase(origin) && destinationCode.equalsIgnoreCase(destination))
                || (originCode.equalsIgnoreCase(destination) && destinationCode.equalsIgnoreCase(origin));
    }

    /** {@code priceCents} less this promotion's discount, rounded down to the cent and never below one cent. */
    public long discountedPrice(long priceCents) {
        if (discountPercent <= 0 || priceCents <= 0) {
            return priceCents;
        }
        return Math.max(1, priceCents * (100L - discountPercent) / 100L);
    }
    public PromotionStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
