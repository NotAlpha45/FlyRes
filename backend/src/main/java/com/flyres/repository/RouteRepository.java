package com.flyres.repository;

import com.flyres.domain.flight.Route;
import com.flyres.domain.flight.RouteOverview;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Stores one-way routes between two airports. Routes are never edited or deleted, because flights refer to them. */
public interface RouteRepository {

    /**
     * Every route with both airports, sorted by origin then destination code, each with the number of SCHEDULED
     * flights departing after {@code now}.
     */
    List<RouteOverview> findAll(LocalDateTime now);

    /** Finds the route with this id, with both airports. */
    Optional<Route> findById(long id);

    /** True if the route from {@code originAirportId} to {@code destinationAirportId} already exists. */
    boolean exists(long originAirportId, long destinationAirportId);

    /** Inserts the route from {@code originAirportId} to {@code destinationAirportId} and returns it. */
    Route insert(long originAirportId, long destinationAirportId);
}
