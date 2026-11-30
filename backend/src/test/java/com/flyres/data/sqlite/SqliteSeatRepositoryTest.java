package com.flyres.data.sqlite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.data.DatabaseManager;
import com.flyres.domain.flight.Seat;
import com.flyres.domain.flight.SeatAvailability;
import com.flyres.fixtures.FlightFixture;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SqliteSeatRepositoryTest {

    private DatabaseManager database;
    private SqliteSeatRepository seats;

    @BeforeEach
    void setUp() throws SQLException {
        database = DatabaseManager.forTesting();
        FlightFixture.insert(database.getConnection());
        seats = new SqliteSeatRepository(database);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    // ---------- insertForFlight (FLY-19) ----------

    /** A flight with no seats yet, on the fixture's WestJet aircraft (id 2). */
    private long seatlessFlight() throws SQLException {
        try (var statement = database.getConnection().createStatement()) {
            statement.execute("""
                    INSERT INTO flights (id, flight_number, route_id, aircraft_id, departure_time, arrival_time,
                                         price_cents, status)
                    VALUES (99, 'WS999', 1, 2, '2030-04-01T09:00', '2030-04-01T10:30', 15900, 'SCHEDULED')""");
        }
        return 99;
    }

    @Test
    void insertForFlight_layout_createsOneSeatPerPositionLabelledLikeTheSeed() throws SQLException {
        long flightId = seatlessFlight();

        int created = seats.insertForFlight(flightId, 12, 10);

        List<String> labels = seats.findByFlight(flightId).stream().map(s -> s.seat().label()).toList();
        assertEquals(120, created);
        assertEquals(120, labels.size());
        assertEquals(List.of("1A", "1B", "1C", "1D", "1E", "1F", "1G", "1H", "1I", "1J", "2A"), labels.subList(0, 11));
        assertEquals("12J", labels.get(119));
        assertTrue(seats.findByFlight(flightId).stream().noneMatch(SeatAvailability::taken));
    }

    @Test
    void insertForFlight_largestLayout_creates600Seats() throws SQLException {
        long flightId = seatlessFlight();

        assertEquals(600, seats.insertForFlight(flightId, 60, 10));
        assertEquals("60J", seats.findByFlight(flightId).get(599).seat().label());
    }

    @Test
    void insertForFlight_smallestLayout_createsOneSeat() throws SQLException {
        long flightId = seatlessFlight();

        assertEquals(1, seats.insertForFlight(flightId, 1, 1));
        assertEquals("1A", seats.findByFlight(flightId).get(0).seat().label());
    }

    private SeatAvailability seat(long flightId, String label) {
        return seats.findByFlight(flightId).stream()
                .filter(s -> s.seat().label().equals(label)).findFirst().orElseThrow();
    }

    @Test
    void findByFlight_returnsEverySeatInMapOrder() {
        // WS aircraft: 3 rows x 2 seats.
        List<String> labels = seats.findByFlight(FlightFixture.WS200).stream().map(s -> s.seat().label()).toList();

        assertEquals(List.of("1A", "1B", "2A", "2B", "3A", "3B"), labels);
    }

    @Test
    void findByFlight_rowsTenAndAbove_sortNumerically() throws SQLException {
        try (PreparedStatement insert = database.getConnection()
                .prepareStatement("INSERT INTO seats (flight_id, seat_label) VALUES (?, ?)")) {
            for (int row = 4; row <= 11; row++) {
                insert.setLong(1, FlightFixture.WS200);
                insert.setString(2, row + "A");
                insert.executeUpdate();
            }
        }

        List<String> labels = seats.findByFlight(FlightFixture.WS200).stream().map(s -> s.seat().label()).toList();

        assertEquals("9A", labels.get(labels.size() - 3));
        assertEquals("10A", labels.get(labels.size() - 2));
        assertEquals("11A", labels.get(labels.size() - 1));
    }

    @Test
    void findByFlight_confirmedIsTakenCancelledIsFree() {
        // Fixture: AC104 1A CONFIRMED, 1B CANCELLED.
        assertTrue(seat(FlightFixture.AC104, "1A").taken());
        assertFalse(seat(FlightFixture.AC104, "1B").taken());
        assertFalse(seat(FlightFixture.AC104, "2A").taken());
    }

    @Test
    void findByFlight_afterCancelling_seatIsFreeAgain() throws SQLException {
        try (Statement statement = database.getConnection().createStatement()) {
            statement.execute("UPDATE reservations SET status = 'CANCELLED', cancelled_at = '2030-03-05T00:00:00' "
                    + "WHERE confirmation_code = 'CONF01'");
        }

        assertFalse(seat(FlightFixture.AC104, "1A").taken());
    }

    @Test
    void findById_returnsSeatOrEmpty() {
        Seat first = seats.findByFlight(FlightFixture.AC104).get(0).seat();

        assertEquals(first, seats.findById(first.id()).orElseThrow());
        assertTrue(seats.findById(99_999).isEmpty());
    }
}
