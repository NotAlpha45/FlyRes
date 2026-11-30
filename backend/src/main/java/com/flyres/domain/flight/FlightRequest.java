package com.flyres.domain.flight;

import java.time.LocalDateTime;

/**
 * What an administrator enters to create a flight, unvalidated. Times are local airport time; the price is in
 * cents. {@code FlightManagementController} checks every field.
 */
public record FlightRequest(String flightNumber, long routeId, long aircraftId, LocalDateTime departure,
                            LocalDateTime arrival, long priceCents) {
}
