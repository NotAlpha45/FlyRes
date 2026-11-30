package com.flyres.domain.flight;

import java.time.LocalDateTime;

/**
 * The parts of a flight an administrator may change after creating it: the schedule and the price. The flight
 * number, route and aircraft are fixed, because seats and reservations depend on them.
 */
public record FlightUpdate(LocalDateTime departure, LocalDateTime arrival, long priceCents) {
}
