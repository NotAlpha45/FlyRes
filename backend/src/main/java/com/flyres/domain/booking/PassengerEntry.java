package com.flyres.domain.booking;

import java.util.Objects;

/** One line of a flight's passenger list: a confirmed reservation's seat, customer and confirmation code. */
public record PassengerEntry(String seatLabel, String customerName, String email, String confirmationCode) {

    public PassengerEntry {
        Objects.requireNonNull(seatLabel, "seatLabel");
        Objects.requireNonNull(customerName, "customerName");
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(confirmationCode, "confirmationCode");
    }
}
