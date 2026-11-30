package com.flyres.data.sqlite;

import com.flyres.common.exception.DataAccessException;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.AircraftOverview;
import com.flyres.domain.flight.AircraftRequest;
import com.flyres.domain.flight.Airline;
import com.flyres.repository.AircraftRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** SQLite implementation of {@link AircraftRepository}. */
public final class SqliteAircraftRepository implements AircraftRepository {

    private static final String SELECT_AIRCRAFT = """
            SELECT ac.id, ac.registration, ac.model, ac.seat_rows, ac.seats_per_row,
                   al.id AS airline_id, al.iata_code, al.name AS airline_name
              FROM aircraft ac
              JOIN airlines al ON al.id = ac.airline_id""";

    private final DatabaseManager database;

    public SqliteAircraftRepository(DatabaseManager database) {
        this.database = database;
    }

    @Override
    public List<AircraftOverview> findAll(LocalDateTime now) {
        String sql = """
                SELECT ac.id, ac.registration, ac.model, ac.seat_rows, ac.seats_per_row,
                       al.id AS airline_id, al.iata_code, al.name AS airline_name,
                       (SELECT count(*) FROM flights f
                         WHERE f.aircraft_id = ac.id AND f.status = 'SCHEDULED' AND f.departure_time > ?)
                           AS upcoming_flights
                  FROM aircraft ac
                  JOIN airlines al ON al.id = ac.airline_id
                 ORDER BY ac.registration""";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setString(1, SqliteFlightRepository.FLIGHT_TIME.format(now));
            try (ResultSet rows = statement.executeQuery()) {
                List<AircraftOverview> fleet = new ArrayList<>();
                while (rows.next()) {
                    fleet.add(new AircraftOverview(toAircraft(rows), rows.getInt("upcoming_flights")));
                }
                return fleet;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load the fleet", e);
        }
    }

    @Override
    public Optional<Aircraft> findById(long id) {
        String sql = SELECT_AIRCRAFT + " WHERE ac.id = ?";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? Optional.of(toAircraft(row)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load aircraft " + id, e);
        }
    }

    @Override
    public boolean existsByRegistration(String registration, Long excludeId) {
        String sql = "SELECT 1 FROM aircraft WHERE registration = ? AND (? IS NULL OR id <> ?)";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setString(1, registration);
            if (excludeId == null) {
                statement.setNull(2, Types.INTEGER);
                statement.setNull(3, Types.INTEGER);
            } else {
                statement.setLong(2, excludeId);
                statement.setLong(3, excludeId);
            }
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not check aircraft registration", e);
        }
    }

    @Override
    public boolean hasFlights(long aircraftId) {
        String sql = "SELECT 1 FROM flights WHERE aircraft_id = ? LIMIT 1";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setLong(1, aircraftId);
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not check flights of aircraft " + aircraftId, e);
        }
    }

    @Override
    public Aircraft insert(AircraftRequest request) {
        String sql = """
                INSERT INTO aircraft (airline_id, registration, model, seat_rows, seats_per_row)
                VALUES (?, ?, ?, ?, ?)
                RETURNING id""";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            bind(statement, request);
            long id;
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                id = row.getLong(1);
            }
            return findById(id).orElseThrow();
        } catch (SQLException e) {
            throw new DataAccessException("Could not insert aircraft " + request.registration(), e);
        }
    }

    @Override
    public Aircraft update(long id, AircraftRequest request) {
        String sql = """
                UPDATE aircraft
                   SET airline_id = ?, registration = ?, model = ?, seat_rows = ?, seats_per_row = ?
                 WHERE id = ?""";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            bind(statement, request);
            statement.setLong(6, id);
            statement.executeUpdate();
            return findById(id).orElseThrow();
        } catch (SQLException e) {
            throw new DataAccessException("Could not update aircraft " + id, e);
        }
    }

    private static void bind(PreparedStatement statement, AircraftRequest request) throws SQLException {
        statement.setLong(1, request.airlineId());
        statement.setString(2, request.registration());
        statement.setString(3, request.model());
        statement.setInt(4, request.seatRows());
        statement.setInt(5, request.seatsPerRow());
    }

    private Connection connection() {
        return database.getConnection();
    }

    private static Aircraft toAircraft(ResultSet row) throws SQLException {
        Airline airline = new Airline(row.getLong("airline_id"), row.getString("iata_code"),
                row.getString("airline_name"));
        return new Aircraft(row.getLong("id"), airline, row.getString("registration"), row.getString("model"),
                row.getInt("seat_rows"), row.getInt("seats_per_row"));
    }
}
