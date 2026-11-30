package com.flyres.repository;

import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.AircraftOverview;
import com.flyres.domain.flight.AircraftRequest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Stores the fleet. Aircraft are never deleted, because flights refer to them. */
public interface AircraftRepository {

    /**
     * Every aircraft with its airline, sorted by registration, each with the number of SCHEDULED flights
     * departing after {@code now}.
     */
    List<AircraftOverview> findAll(LocalDateTime now);

    /** Finds the aircraft with this id, with its airline. */
    Optional<Aircraft> findById(long id);

    /** True if an aircraft other than {@code excludeId} (null: none excluded) has this registration. */
    boolean existsByRegistration(String registration, Long excludeId);

    /** True if any flight, in any status, uses this aircraft. */
    boolean hasFlights(long aircraftId);

    /** Inserts an aircraft from validated, normalised values and returns it with its id and airline. */
    Aircraft insert(AircraftRequest request);

    /** Replaces aircraft {@code id}'s airline, registration, model and layout; returns it as stored. */
    Aircraft update(long id, AircraftRequest request);
}
