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

    public Promotion(long id, String title, String description, YearMonth targetMonth, PromotionStatus status,
                     LocalDateTime createdAt) {
        this.id = id;
        this.title = Objects.requireNonNull(title, "title");
        this.description = Objects.requireNonNull(description, "description");
        this.targetMonth = Objects.requireNonNull(targetMonth, "targetMonth");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /** Creates a new, unsaved scheduled promotion. */
    public static Promotion scheduled(String title, String description, YearMonth targetMonth, LocalDateTime createdAt) {
        return new Promotion(0, title, description, targetMonth, PromotionStatus.SCHEDULED, createdAt);
    }

    /** SCHEDULED → ARCHIVED. */
    public void archive() {
        if (status == PromotionStatus.ARCHIVED) {
            throw new IllegalStateException("This promotion is already archived.");
        }
        status = PromotionStatus.ARCHIVED;
    }

    /** Returns the same promotion identity and creation time with edited content. */
    public Promotion withDetails(String newTitle, String newDescription, YearMonth newTargetMonth) {
        if (status != PromotionStatus.SCHEDULED) {
            throw new IllegalStateException("Only scheduled promotions can be changed.");
        }
        return new Promotion(id, newTitle, newDescription, newTargetMonth, status, createdAt);
    }

    public long getId() { return id; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public YearMonth getTargetMonth() { return targetMonth; }
    public PromotionStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
