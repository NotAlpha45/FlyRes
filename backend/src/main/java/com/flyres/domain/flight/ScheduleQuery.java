package com.flyres.domain.flight;

import java.time.LocalDate;

/**
 * What an agent or administrator asks the flight schedule for: departures from {@code from} to {@code to},
 * both dates inclusive. {@code airlineCode} and {@code originCode} are optional IATA codes (null or blank means
 * every airline or every origin). The control validates the values; this record only carries them.
 */
public record ScheduleQuery(LocalDate from, LocalDate to, String airlineCode, String originCode) {
}
