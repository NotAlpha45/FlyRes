package com.flyres.domain.booking;

/** Count and refund total for reservations affected by archiving a flight. */
public record ArchiveImpact(int reservationsToCancel, long refundTotalCents) {
}
