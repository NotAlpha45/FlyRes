package com.flyres.domain.flight;

import java.util.Objects;

/** One row of the admin route list: a route and how many scheduled flights still depart on it. */
public record RouteOverview(Route route, int upcomingFlightCount) {

    public RouteOverview {
        Objects.requireNonNull(route, "route");
        if (upcomingFlightCount < 0) {
            throw new IllegalArgumentException("upcomingFlightCount must not be negative");
        }
    }
}
