package com.flyres.domain.user;

import com.flyres.domain.booking.PaymentRecord;
import com.flyres.domain.booking.ReservationSummary;
import java.util.List;
import java.util.Objects;

/**
 * Everything an agent sees about one customer, loaded in one control call: their details, their trips
 * (with effective statuses, so a departed trip shows as COMPLETED) and their payment records.
 */
public record CustomerProfile(Customer customer, List<ReservationSummary> reservations,
                              List<PaymentRecord> payments) {

    public CustomerProfile {
        Objects.requireNonNull(customer, "customer");
        reservations = List.copyOf(reservations);
        payments = List.copyOf(payments);
    }
}
