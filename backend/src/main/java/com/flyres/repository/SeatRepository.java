package com.flyres.repository;

import com.flyres.domain.flight.Seat;
import com.flyres.domain.flight.SeatAvailability;
import java.util.List;
import java.util.Optional;

/** Access to the seats of each flight. */
public interface SeatRepository {

    /** Every seat of the flight with whether it has a CONFIRMED reservation, in seat-map order. */
    List<SeatAvailability> findByFlight(long flightId);

    /** The seat with this id. */
    Optional<Seat> findById(long seatId);

    /**
     * Generates one seat per position of a {@code seatRows × seatsPerRow} layout for a new flight, labelled
     * {@code 1A, 1B, …} exactly like {@code seed.sql}; returns the number of seats created.
     */
    int insertForFlight(long flightId, int seatRows, int seatsPerRow);
}
