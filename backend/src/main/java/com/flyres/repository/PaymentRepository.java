package com.flyres.repository;

import com.flyres.domain.booking.Payment;
import com.flyres.domain.booking.PaymentRecord;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Storage for payments. Only COMPLETED and REFUNDED payments are stored, one per reservation. */
public interface PaymentRepository {

    /** Saves a COMPLETED payment for {@code reservationId} and returns it with its new id. */
    Payment insert(long reservationId, Payment payment);

    /** The payment of the reservation, if any. */
    Optional<Payment> findByReservationId(long reservationId);

    /**
     * Marks the reservation's COMPLETED payment REFUNDED at {@code at}. Throws {@link IllegalStateException}
     * if there is no COMPLETED payment to refund, so a payment is never refunded twice.
     */
    void markRefunded(long reservationId, LocalDateTime at);

    /** Every payment the customer has made, with its booking code and flight number, newest first. */
    List<PaymentRecord> findRecordsByCustomer(long customerId);
}
