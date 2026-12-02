package com.flyres.repository;

import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.FlightRequest;
import com.flyres.domain.flight.FlightStatusFilter;
import com.flyres.domain.flight.FlightSummary;
import com.flyres.domain.flight.FlightUpdate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Access to flights and their seat availability. */
public interface FlightRepository {

    /**
     * {@code SCHEDULED} flights from {@code originCode} to {@code destinationCode} departing at or after
     * {@code from} and, when {@code toExclusive} is not null, before it; limited to one airline when
     * {@code airlineCode} is not null. Sorted by departure time, then flight number.
     */
    List<FlightSummary> search(String originCode, String destinationCode, LocalDateTime from,
                               LocalDateTime toExclusive, String airlineCode);

    /**
     * {@code SCHEDULED} flights departing at or after {@code fromInclusive} and before {@code toExclusive}, on
     * every route; limited to one airline and one origin airport when {@code airlineCode} / {@code originCode}
     * are not null. Sorted by departure time, then flight number.
     */
    List<FlightSummary> findSchedule(LocalDateTime fromInclusive, LocalDateTime toExclusive, String airlineCode,
                                     String originCode);

    /** The flight with this id, whatever its status. */
    Optional<Flight> findById(long id);

    /**
     * Every flight departing at or after {@code fromInclusive} and before {@code toExclusive} that matches
     * {@code filter} (DEPARTED and SCHEDULED are told apart by {@code now}), for the admin Flights screen.
     * Sorted by departure time, then flight number.
     */
    List<FlightSummary> findAllForAdmin(LocalDateTime fromInclusive, LocalDateTime toExclusive,
                                        FlightStatusFilter filter, LocalDateTime now);

    /** True if a flight other than {@code excludeId} (null: none excluded) has this number and departure. */
    boolean existsByNumberAndDeparture(String flightNumber, LocalDateTime departure, Long excludeId);

    /**
     * A non-archived flight other than {@code excludeId} on aircraft {@code aircraftId} whose time overlaps
     * {@code [departure, arrival)}, if there is one.
     */
    Optional<Flight> findOverlappingFlight(long aircraftId, LocalDateTime departure, LocalDateTime arrival,
                                           Long excludeId);

    /** Inserts a SCHEDULED flight from validated values and returns it; its seats are added separately. */
    Flight insert(FlightRequest request);

    /** Replaces flight {@code id}'s departure, arrival and price. */
    void update(long id, FlightUpdate update);

    /** Marks flight {@code id} ARCHIVED. */
    void markArchived(long id);
}
