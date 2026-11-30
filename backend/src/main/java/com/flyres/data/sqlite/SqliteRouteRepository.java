package com.flyres.data.sqlite;

import com.flyres.common.exception.DataAccessException;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.flight.Airport;
import com.flyres.domain.flight.Route;
import com.flyres.domain.flight.RouteOverview;
import com.flyres.repository.RouteRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** SQLite implementation of {@link RouteRepository}. */
public final class SqliteRouteRepository implements RouteRepository {

    private static final String ROUTE_COLUMNS = """
            r.id,
            o.id AS origin_id, o.iata_code AS origin_code, o.name AS origin_name,
            o.city AS origin_city, o.country AS origin_country,
            d.id AS destination_id, d.iata_code AS destination_code, d.name AS destination_name,
            d.city AS destination_city, d.country AS destination_country""";

    private static final String ROUTE_JOINS = """
             FROM routes r
             JOIN airports o ON o.id = r.origin_airport_id
             JOIN airports d ON d.id = r.destination_airport_id""";

    private final DatabaseManager database;

    public SqliteRouteRepository(DatabaseManager database) {
        this.database = database;
    }

    @Override
    public List<RouteOverview> findAll(LocalDateTime now) {
        String sql = "SELECT " + ROUTE_COLUMNS + """
                ,
                       (SELECT count(*) FROM flights f
                         WHERE f.route_id = r.id AND f.status = 'SCHEDULED' AND f.departure_time > ?)
                           AS upcoming_flights
                """ + ROUTE_JOINS + " ORDER BY o.iata_code, d.iata_code";
        // The text blocks have no trailing newline, so each join above is kept apart by an explicit space or line.
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setString(1, SqliteFlightRepository.FLIGHT_TIME.format(now));
            try (ResultSet rows = statement.executeQuery()) {
                List<RouteOverview> routes = new ArrayList<>();
                while (rows.next()) {
                    routes.add(new RouteOverview(toRoute(rows), rows.getInt("upcoming_flights")));
                }
                return routes;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load routes", e);
        }
    }

    @Override
    public Optional<Route> findById(long id) {
        String sql = "SELECT " + ROUTE_COLUMNS + " " + ROUTE_JOINS + " WHERE r.id = ?";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? Optional.of(toRoute(row)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not load route " + id, e);
        }
    }

    @Override
    public boolean exists(long originAirportId, long destinationAirportId) {
        String sql = "SELECT 1 FROM routes WHERE origin_airport_id = ? AND destination_airport_id = ?";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setLong(1, originAirportId);
            statement.setLong(2, destinationAirportId);
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not check route", e);
        }
    }

    @Override
    public Route insert(long originAirportId, long destinationAirportId) {
        String sql = "INSERT INTO routes (origin_airport_id, destination_airport_id) VALUES (?, ?) RETURNING id";
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            statement.setLong(1, originAirportId);
            statement.setLong(2, destinationAirportId);
            long id;
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                id = row.getLong(1);
            }
            return findById(id).orElseThrow();
        } catch (SQLException e) {
            throw new DataAccessException("Could not insert route", e);
        }
    }

    private Connection connection() {
        return database.getConnection();
    }

    private static Route toRoute(ResultSet row) throws SQLException {
        return new Route(row.getLong("id"), airport(row, "origin"), airport(row, "destination"));
    }

    private static Airport airport(ResultSet row, String prefix) throws SQLException {
        return new Airport(row.getLong(prefix + "_id"), row.getString(prefix + "_code"), row.getString(prefix + "_name"),
                row.getString(prefix + "_city"), row.getString(prefix + "_country"));
    }
}
