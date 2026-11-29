package com.flyres.domain.booking;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * One stored payment as an agent sees it on a customer's profile: which booking and flight it paid for,
 * how much, and which card. Only the last 4 digits of the card exist anywhere in FlyRes.
 * {@code refundedAt} is null unless the payment was refunded.
 */
public record PaymentRecord(String confirmationCode, String flightNumber, long amountCents, String cardholderName,
                            String cardLast4, PaymentStatus status, LocalDateTime paidAt, LocalDateTime refundedAt) {

    public PaymentRecord {
        Objects.requireNonNull(confirmationCode, "confirmationCode");
        Objects.requireNonNull(flightNumber, "flightNumber");
        Objects.requireNonNull(cardholderName, "cardholderName");
        Objects.requireNonNull(cardLast4, "cardLast4");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(paidAt, "paidAt");
    }

    public boolean isRefunded() {
        return status == PaymentStatus.REFUNDED;
    }
}
