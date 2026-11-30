package com.flyres.domain.flight;

/**
 * Which flights the admin Flights screen lists. {@code DEPARTED} is derived from the departure time (a stored
 * {@code SCHEDULED} flight whose departure has passed), like everywhere else.
 */
public enum FlightStatusFilter {
    /** Stored SCHEDULED and not yet departed. */
    SCHEDULED,
    /** Stored SCHEDULED and already departed. */
    DEPARTED,
    /** Stored ARCHIVED. */
    ARCHIVED,
    /** Every flight. */
    ALL
}
