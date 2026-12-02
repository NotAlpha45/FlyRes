package com.flyres.data.sqlite;

import com.flyres.common.exception.DataAccessException;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.Airline;
import com.flyres.domain.flight.Airport;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.FlightRequest;
import com.flyres.domain.flight.FlightStatus;
import com.flyres.domain.flight.FlightStatusFilter;
import com.flyres.domain.flight.FlightSummary;
import com.flyres.domain.flight.FlightUpdate;
import com.flyres.domain.flight.Route;
import com.flyres.repository.FlightRepository;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * SQLite implementation of {@link FlightRepository}. Flight times are stored as {@code yyyy-MM-ddTHH:mm}
 * text, so range filters compare strings in that same format.
 */
public final class SqliteFlightRepository implements FlightRepository {

    /** Matches the stored {@code departure_time} / {@code arrival_time} format. */
    static final DateTimeFormatter FLIGHT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    /** A flight with its route, both airports, aircraft and airline. */
    private static final String FLIGHT_COLUMNS = """
            SELECT f.id, f.flight_number, f.departure_time, f.arrival_time, f.price_cents, f.status,
                   r.id AS route_id,
                   o.id AS origin_id, o.iata_code AS origin_code, o.name AS origin_name,
                   o.city AS origin_city, o.country AS origin_country,
                   d.id AS destination_id, d.iata_code AS destination_code, d.name AS destination_name,
                   d.city AS destination_city, d.country AS destination_country,
                   ac.id AS aircraft_id, ac.registration, ac.model, ac.seat_rows, ac.seats_per_row,
                   al.id AS airline_id, al.iata_code AS airline_code, al.name AS airline_name
            """;

    /** Seats on the flight minus seats with a CONFIRMED reservation, and the flight's number of seats. */
    private static final String AVAILABLE_SEATS_COLUMN = """
                 , (SELECT COUNT(*) FROM seats s
                    WHERE s.flight_id = f.id
                      AND NOT EXISTS (SELECT 1 FROM reservations res
                                      WHERE res.seat_id = s.id AND res.status = 'CONFIRMED')) AS available_seats
                 , (SELECT COUNT(*) FROM seats s WHERE s.flight_id = f.id) AS seat_count
            """;

    private static final String FLIGHT_JOINS = """
            FROM flights f
            JOIN routes r ON r.id = f.route_id
            JOIN airports o ON o.id = r.origin_airport_id
            JOIN airports d ON d.id = r.destination_airport_id
            JOIN aircraft ac ON ac.id = f.aircraft_id
            JOIN airlines al ON al.id = ac.airline_id
            """;

    private final DatabaseManager database;

    public SqliteFlightRepository(DatabaseManager database) {
        this.database = database;
    }

    @Override
    public List<FlightSummary> search(String originCode, String destinationCode, LocalDateTime from,
                                      LocalDateTime toExclusive, String airlineCode) {
        String sql = FLIGHT_COLUMNS + AVAILABLE_SEATS_COLUMN + FLIGHT_JOINS + """
                WHERE f.status = 'SCHEDULED'
                  AND o.iata_code = ?
                  AND d.iata_code = ?
                  AND f.departure_time >= ?
                  AND (? IS NULL OR f.departure_time < ?)
                  AND (? IS NULL OR al.iata_code = ?)
                ORDER BY f.departure_time, f.flight_number
                """;
        String to = toExclusive == null ? null : FLIGHT_TIME.format(toExclusive);
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, originCode);
            statement.setString(2, destinationCode);
            statement.setString(3, FLIGHT_TIME.format(from));
            statement.setString(4, to);
            statement.setString(5, to);
            statement.setString(6, airlineCode);
            statement.setString(7, airlineCode);
            try (ResultSet rows = statement.executeQuery()) {
                List<FlightSummary> results = new ArrayList<>();
                while (rows.next()) {
                    results.add(summary(rows));
                }
                return results;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not search flights", e);
        }
    }

    @Override
    public List<FlightSummary> findSchedule(LocalDateTime fromInclusive, LocalDateTime toExclusive,
                                            String airlineCode, String originCode) {
        String sql = FLIGHT_COLUMNS + AVAILABLE_SEATS_COLUMN + FLIGHT_JOINS + """
                WHERE f.status = 'SCHEDULED'
                  AND f.departure_time >= ?
                  AND f.departure_time < ?
                  AND (? IS NULL OR al.iata_code = ?)
                  AND (? IS NULL OR o.iata_code = ?)
                ORDER BY f.departure_time, f.flight_number
                """;
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, FLIGHT_TIME.format(fromInclusive));
            statement.setString(2, FLIGHT_TIME.format(toExclusive));
            statement.setString(3, airlineCode);
            statement.setString(4, airlineCode);
            statement.setString(5, originCode);
            statement.setString(6, originCode);
            try (ResultSet rows = statement.executeQuery()) {
                List<FlightSummary> results = new ArrayList<>();
                while (rows.next()) {
                    results.add(summary(rows));
                }
                return results;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load the flight schedule", e);
        }
    }

    @Override
    public Optional<Flight> findById(long id) {
        String sql = FLIGHT_COLUMNS + FLIGHT_JOINS + "WHERE f.id = ?";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? Optional.of(toFlight(row)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load flight " + id, e);
        }
    }

    @Override
    public List<FlightSummary> findAllForAdmin(LocalDateTime fromInclusive, LocalDateTime toExclusive,
                                               FlightStatusFilter filter, LocalDateTime now) {
        String statusCondition = switch (filter) {
            case SCHEDULED -> "AND f.status = 'SCHEDULED' AND f.departure_time > ?";
            case DEPARTED -> "AND f.status = 'SCHEDULED' AND f.departure_time <= ?";
            case ARCHIVED -> "AND f.status = 'ARCHIVED' AND ? IS NOT NULL";
            case ALL -> "AND ? IS NOT NULL";
        };
        String sql = FLIGHT_COLUMNS + AVAILABLE_SEATS_COLUMN + FLIGHT_JOINS
                + "WHERE f.departure_time >= ? AND f.departure_time < ? " + statusCondition
                + " ORDER BY f.departure_time, f.flight_number";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, FLIGHT_TIME.format(fromInclusive));
            statement.setString(2, FLIGHT_TIME.format(toExclusive));
            statement.setString(3, FLIGHT_TIME.format(now));
            try (ResultSet rows = statement.executeQuery()) {
                List<FlightSummary> results = new ArrayList<>();
                while (rows.next()) {
                    results.add(summary(rows));
                }
                return results;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load flights", e);
        }
    }

    @Override
    public boolean existsByNumberAndDeparture(String flightNumber, LocalDateTime departure, Long excludeId) {
        String sql = """
                SELECT 1 FROM flights
                WHERE flight_number = ? AND departure_time = ? AND (? IS NULL OR id <> ?)
                """;
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, flightNumber);
            statement.setString(2, FLIGHT_TIME.format(departure));
            setNullableId(statement, 3, excludeId);
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not check flight " + flightNumber, e);
        }
    }

    @Override
    public Optional<Flight> findOverlappingFlight(long aircraftId, LocalDateTime departure, LocalDateTime arrival,
                                                  Long excludeId) {
        // Two time ranges [a, b) and [c, d) overlap when a < d and c < b.
        String sql = FLIGHT_COLUMNS + FLIGHT_JOINS + """
                WHERE f.aircraft_id = ?
                  AND f.status <> 'ARCHIVED'
                  AND f.departure_time < ?
                  AND f.arrival_time > ?
                  AND (? IS NULL OR f.id <> ?)
                ORDER BY f.departure_time
                LIMIT 1
                """;
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setLong(1, aircraftId);
            statement.setString(2, FLIGHT_TIME.format(arrival));
            statement.setString(3, FLIGHT_TIME.format(departure));
            setNullableId(statement, 4, excludeId);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? Optional.of(toFlight(row)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not check aircraft " + aircraftId + " for overlapping flights", e);
        }
    }

    @Override
    public Flight insert(FlightRequest request) {
        String sql = """
                INSERT INTO flights (flight_number, route_id, aircraft_id, departure_time, arrival_time,
                                     price_cents, status)
                VALUES (?, ?, ?, ?, ?, ?, 'SCHEDULED')
                RETURNING id
                """;
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, request.flightNumber());
            statement.setLong(2, request.routeId());
            statement.setLong(3, request.aircraftId());
            statement.setString(4, FLIGHT_TIME.format(request.departure()));
            statement.setString(5, FLIGHT_TIME.format(request.arrival()));
            statement.setLong(6, request.priceCents());
            long id;
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                id = row.getLong(1);
            }
            return findById(id).orElseThrow();
        } catch (SQLException e) {
            throw new DataAccessException("Could not insert flight " + request.flightNumber(), e);
        }
    }

    @Override
    public void update(long id, FlightUpdate update) {
        String sql = "UPDATE flights SET departure_time = ?, arrival_time = ?, price_cents = ? WHERE id = ?";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setString(1, FLIGHT_TIME.format(update.departure()));
            statement.setString(2, FLIGHT_TIME.format(update.arrival()));
            statement.setLong(3, update.priceCents());
            statement.setLong(4, id);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Could not update flight " + id, e);
        }
    }

    @Override
    public void markArchived(long id) {
        String sql = "UPDATE flights SET status = 'ARCHIVED' WHERE id = ? AND status = 'SCHEDULED'";
        try (PreparedStatement statement = database.getConnection().prepareStatement(sql)) {
            statement.setLong(1, id);
            if (statement.executeUpdate() != 1) {
                throw new IllegalStateException("Flight " + id + " is not SCHEDULED");
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not archive flight " + id, e);
        }
    }

    /** Binds {@code id} twice, at {@code index} and {@code index + 1}, for an "(? IS NULL OR id <> ?)" test. */
    private static void setNullableId(PreparedStatement statement, int index, Long id) throws SQLException {
        if (id == null) {
            statement.setNull(index, Types.INTEGER);
            statement.setNull(index + 1, Types.INTEGER);
        } else {
            statement.setLong(index, id);
            statement.setLong(index + 1, id);
        }
    }

    private static FlightSummary summary(ResultSet row) throws SQLException {
        return new FlightSummary(toFlight(row), row.getInt("available_seats"), row.getInt("seat_count"));
    }

    private static Flight toFlight(ResultSet row) throws SQLException {
        Airport origin = new Airport(row.getLong("origin_id"), row.getString("origin_code"),
                row.getString("origin_name"), row.getString("origin_city"), row.getString("origin_country"));
        Airport destination = new Airport(row.getLong("destination_id"), row.getString("destination_code"),
                row.getString("destination_name"), row.getString("destination_city"),
                row.getString("destination_country"));
        Airline airline = new Airline(row.getLong("airline_id"), row.getString("airline_code"),
                row.getString("airline_name"));
        Aircraft aircraft = new Aircraft(row.getLong("aircraft_id"), airline, row.getString("registration"),
                row.getString("model"), row.getInt("seat_rows"), row.getInt("seats_per_row"));
        return new Flight(
                row.getLong("id"),
                row.getString("flight_number"),
                new Route(row.getLong("route_id"), origin, destination),
                aircraft,
                LocalDateTime.parse(row.getString("departure_time")),
                LocalDateTime.parse(row.getString("arrival_time")),
                row.getLong("price_cents"),
                FlightStatus.valueOf(row.getString("status")));
    }
}
