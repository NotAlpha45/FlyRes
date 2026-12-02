package com.flyres.data.sqlite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.DataAccessException;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.booking.PassengerEntry;
import com.flyres.domain.booking.Reservation;
import com.flyres.domain.booking.ReservationStatus;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.Seat;
import com.flyres.fixtures.FlightFixture;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SqliteReservationRepositoryTest {

    private DatabaseManager database;
    private SqliteFlightRepository flights;
    private SqliteSeatRepository seats;
    private SqliteReservationRepository reservations;

    @BeforeEach
    void setUp() throws SQLException {
        database = DatabaseManager.forTesting();
        FlightFixture.insert(database.getConnection());
        flights = new SqliteFlightRepository(database);
        seats = new SqliteSeatRepository(database);
        reservations = new SqliteReservationRepository(database, flights);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void insert_thenFind_restoresReservationAndFlight() {
        Reservation saved = reservations.insert(confirmed(FlightFixture.WS200, "QW2345", "1A"));
        Reservation found = reservations.findById(saved.getId()).orElseThrow();

        assertTrue(saved.getId() > 0);
        assertEquals("QW2345", found.getConfirmationCode());
        assertEquals(1, found.getCustomerId());
        assertEquals("1A", found.getSeat().label());
        assertEquals("WS200", found.getFlight().getFlightNumber());
        assertEquals(15900, found.getAmountCents());
        assertEquals(ReservationStatus.CONFIRMED, found.getStatus());
        assertEquals(LocalDateTime.of(2030, 3, 10, 12, 0), found.getCreatedAt().orElseThrow());
        assertTrue(reservations.existsByCode("QW2345"));
        assertTrue(reservations.hasConfirmedOnFlight(1, FlightFixture.WS200));
    }

    @Test
    void insert_sameConfirmedSeat_translatesUniqueIndexViolation() {
        Reservation first = confirmed(FlightFixture.WS200, "QW2345", "1A");
        Reservation second = confirmed(FlightFixture.WS200, "RT6789", "1A");
        reservations.insert(first);

        BookingException failure = assertThrows(BookingException.class, () -> reservations.insert(second));

        assertEquals("Seat 1A was just taken. Pick another seat.", failure.getMessage());
    }

    @Test
    void insert_duplicateConfirmationCode_isNotReportedAsSeatTaken() {
        reservations.insert(confirmed(FlightFixture.WS200, "QW2345", "1A"));

        assertThrows(DataAccessException.class,
                () -> reservations.insert(confirmed(FlightFixture.WS200, "QW2345", "1B")));
    }

    @Test
    void findByCustomer_returnsAllOfTheirReservationsWithFlightAndSeat() {
        // FlightFixture already holds CONF01 (AC104 1A, CONFIRMED) and CANC01 (AC104 1B, CANCELLED) for customer 1.
        reservations.insert(confirmed(FlightFixture.WS200, "QW2345", "2B"));

        var found = reservations.findByCustomer(1);

        assertEquals(java.util.List.of("CONF01", "CANC01", "QW2345"),
                found.stream().map(Reservation::getConfirmationCode).toList());
        Reservation cancelled = found.get(1);
        assertEquals(ReservationStatus.CANCELLED, cancelled.getStatus());
        assertTrue(cancelled.getCancelledAt().isPresent());
        assertEquals("1B", cancelled.getSeat().label());
        assertEquals("AC104", cancelled.getFlight().getFlightNumber());
        assertEquals("WS200", found.get(2).getFlight().getFlightNumber());
    }

    @Test
    void findByCustomer_otherCustomerOrNone_isEmpty() {
        assertTrue(reservations.findByCustomer(2).isEmpty());
    }

    @Test
    void markCancelled_confirmed_cancelsAndFreesTheSeat() {
        Reservation saved = reservations.insert(confirmed(FlightFixture.WS200, "QW2345", "2A"));
        LocalDateTime at = LocalDateTime.of(2030, 3, 10, 13, 0);

        reservations.markCancelled(saved.getId(), at);

        Reservation found = reservations.findById(saved.getId()).orElseThrow();
        assertEquals(ReservationStatus.CANCELLED, found.getStatus());
        assertEquals(at, found.getCancelledAt().orElseThrow());
        assertFalse(seats.findByFlight(FlightFixture.WS200).stream()
                .filter(s -> s.seat().label().equals("2A")).findFirst().orElseThrow().taken());
        // The seat can be booked again.
        reservations.insert(confirmed(FlightFixture.WS200, "RT6789", "2A"));
    }

    @Test
    void markCancelled_alreadyCancelled_throwsIllegalState() {
        Reservation saved = reservations.insert(confirmed(FlightFixture.WS200, "QW2345", "2A"));
        reservations.markCancelled(saved.getId(), LocalDateTime.of(2030, 3, 10, 13, 0));

        assertThrows(IllegalStateException.class,
                () -> reservations.markCancelled(saved.getId(), LocalDateTime.of(2030, 3, 10, 14, 0)));
    }

    private Seat seatOn(long flightId, String label) {
        return seats.findByFlight(flightId).stream().map(availability -> availability.seat())
                .filter(candidate -> candidate.label().equals(label)).findFirst().orElseThrow();
    }

    @Test
    void updateSeat_freeSeat_movesReservationAndFreesOldSeat() {
        Reservation saved = reservations.insert(confirmed(FlightFixture.WS200, "QW2345", "1A"));

        reservations.updateSeat(saved.getId(), seatOn(FlightFixture.WS200, "3B"));

        Reservation found = reservations.findById(saved.getId()).orElseThrow();
        assertEquals("3B", found.getSeat().label());
        assertEquals("QW2345", found.getConfirmationCode());
        assertFalse(seats.findByFlight(FlightFixture.WS200).stream()
                .filter(s -> s.seat().label().equals("1A")).findFirst().orElseThrow().taken());
    }

    @Test
    void updateSeat_seatHeldByAnotherConfirmedReservation_throwsSeatTaken() {
        reservations.insert(confirmed(FlightFixture.WS200, "QW2345", "1A"));
        Reservation mine = reservations.insert(confirmed(FlightFixture.WS200, "RT6789", "1B"));

        BookingException failure = assertThrows(BookingException.class,
                () -> reservations.updateSeat(mine.getId(), seatOn(FlightFixture.WS200, "1A")));

        assertEquals("Seat 1A was just taken. Pick another seat.", failure.getMessage());
        assertEquals("1B", reservations.findById(mine.getId()).orElseThrow().getSeat().label());
    }

    @Test
    void updateSeat_cancelledReservation_throwsIllegalState() {
        Reservation saved = reservations.insert(confirmed(FlightFixture.WS200, "QW2345", "1A"));
        reservations.markCancelled(saved.getId(), LocalDateTime.of(2030, 3, 10, 13, 0));

        assertThrows(IllegalStateException.class,
                () -> reservations.updateSeat(saved.getId(), seatOn(FlightFixture.WS200, "3B")));
    }

    @Test
    void findById_unknownId_isEmpty() {
        assertFalse(reservations.findById(999).isPresent());
    }

    // ---------- findPassengers (FLY-16) ----------

    @Test
    void findPassengers_confirmedOnlyWithCustomerDetails() {
        List<PassengerEntry> passengers = reservations.findPassengers(FlightFixture.AC104);

        assertEquals(List.of(new PassengerEntry("1A", "Test Customer", "test@example.com", "CONF01")), passengers);
    }

    @Test
    void findConfirmedByFlight_seedData_returnsOnlyConfirmedReservations() {
        try (DatabaseManager seeded = DatabaseManager.forTestingWithSeedData()) {
            SqliteFlightRepository seededFlights = new SqliteFlightRepository(seeded);
            SqliteReservationRepository seededReservations =
                    new SqliteReservationRepository(seeded, seededFlights);

            List<Reservation> confirmed = seededReservations.findConfirmedByFlight(3);

            assertEquals(List.of("MK7Q2D", "OM3H8P"), confirmed.stream()
                    .map(Reservation::getConfirmationCode).sorted().toList());
        }
    }

    @Test
    void findPassengers_flightWithoutReservations_isEmpty() {
        assertTrue(reservations.findPassengers(FlightFixture.WS300).isEmpty());
    }

    @Test
    void findPassengers_seedData_ordersRowsNumerically() {
        try (DatabaseManager seeded = DatabaseManager.forTestingWithSeedData()) {
            SqliteFlightRepository seededFlights = new SqliteFlightRepository(seeded);
            SqliteSeatRepository seededSeats = new SqliteSeatRepository(seeded);
            SqliteReservationRepository seededReservations = new SqliteReservationRepository(seeded, seededFlights);
            // WS101 (flight 3) already has Maya on 12A and Omar on 12B; add 2C and 10A.
            Flight ws101 = seededFlights.findById(3).orElseThrow();
            for (String[] booking : new String[][] {{"10A", "TEN10A"}, {"2C", "TWO02C"}}) {
                Seat seat = seededSeats.findByFlight(3).stream().map(availability -> availability.seat())
                        .filter(candidate -> candidate.label().equals(booking[0])).findFirst().orElseThrow();
                Reservation reservation = Reservation.pending(4, seat, ws101, ws101.getPriceCents());
                reservation.confirm(booking[1], LocalDateTime.of(2030, 3, 10, 12, 0));
                seededReservations.insert(reservation);
            }

            List<PassengerEntry> passengers = seededReservations.findPassengers(3);

            assertEquals(List.of("2C", "10A", "12A", "12B"),
                    passengers.stream().map(PassengerEntry::seatLabel).toList());
            assertEquals(new PassengerEntry("12A", "Maya Patel", "maya@example.com", "MK7Q2D"), passengers.get(2));
            assertEquals(new PassengerEntry("12B", "Omar Haddad", "omar@example.com", "OM3H8P"), passengers.get(3));
        }
    }

    private Reservation confirmed(long flightId, String code, String label) {
        Flight flight = flights.findById(flightId).orElseThrow();
        Seat seat = seats.findByFlight(flightId).stream().map(availability -> availability.seat())
                .filter(candidate -> candidate.label().equals(label)).findFirst().orElseThrow();
        Reservation reservation = Reservation.pending(1, seat, flight, flight.getPriceCents());
        reservation.confirm(code, LocalDateTime.of(2030, 3, 10, 12, 0));
        return reservation;
    }
}