package com.flyres.domain.flight;

import java.util.Objects;

/** One row of the admin fleet list: an aircraft and how many scheduled flights it still has to fly. */
public record AircraftOverview(Aircraft aircraft, int upcomingFlightCount) {

    public AircraftOverview {
        Objects.requireNonNull(aircraft, "aircraft");
        if (upcomingFlightCount < 0) {
            throw new IllegalArgumentException("upcomingFlightCount must not be negative");
        }
    }
}
