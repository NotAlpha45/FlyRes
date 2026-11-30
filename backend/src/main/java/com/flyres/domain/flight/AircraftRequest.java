package com.flyres.domain.flight;

/**
 * What an administrator types to add or edit an aircraft, unvalidated: the operating airline, the
 * registration (e.g. {@code C-FDAC}), the model and the seat layout {@code seatRows × seatsPerRow}.
 * {@code FlightManagementController} checks every field.
 */
public record AircraftRequest(long airlineId, String registration, String model, int seatRows, int seatsPerRow) {
}
