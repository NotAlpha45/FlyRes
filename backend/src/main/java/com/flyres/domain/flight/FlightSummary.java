package com.flyres.domain.flight;

import java.util.Objects;

/**
 * A flight in a result list, with its number of seats ({@code seatCount}: the seats generated when the flight was
 * created, which can differ from its aircraft's current layout) and how many of them have no confirmed reservation.
 */
public record FlightSummary(Flight flight, int availableSeats, int seatCount) {

    public FlightSummary {
        Objects.requireNonNull(flight, "flight");
        if (availableSeats < 0) {
            throw new IllegalArgumentException("Available seats cannot be negative");
        }
        if (seatCount < availableSeats) {
            throw new IllegalArgumentException("A flight cannot have more free seats than seats");
        }
    }

    /** Seats with a confirmed reservation. */
    public int bookedSeats() {
        return seatCount - availableSeats;
    }
}
