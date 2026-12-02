package com.flyres.data.sqlite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.DataAccessException;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.flight.Route;
import com.flyres.domain.flight.RouteOverview;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Runs on the seeded network: airports 1 YYC, 2 YVR, 3 YYZ, 4 YUL, 5 YEG, 6 YOW, 7 YHZ; 11 routes; 16 flights,
 * one of them (F8603) archived.
 */
class SqliteRouteRepositoryTest {

    private static final long YYC = 1;
    private static final long YVR = 2;
    private static final long YHZ = 7;

    private DatabaseManager database;
    private SqliteRouteRepository repository;

    @BeforeEach
    void setUp() {
        database = DatabaseManager.forTestingWithSeedData();
        repository = new SqliteRouteRepository(database);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void findAll_seededRoutes_sortedByOriginThenDestination() {
        List<String> routes = codes(repository.findAll(LocalDateTime.now()));

        assertEquals(11, routes.size());
        assertEquals(routes.stream().sorted().toList(), routes);
        assertTrue(routes.contains("YYC-YVR"));
        assertTrue(routes.contains("YOW-YYC"));
    }

    @Test
    void findAll_longAgo_countsEveryScheduledFlightButNotArchived() {
        int total = repository.findAll(LocalDateTime.of(2000, 1, 1, 0, 0)).stream()
                .mapToInt(RouteOverview::upcomingFlightCount).sum();

        assertEquals(16, total);
    }

    @Test
    void findAll_farFuture_countsNothingAsUpcoming() {
        assertTrue(repository.findAll(LocalDateTime.of(2999, 1, 1, 0, 0)).stream()
                .allMatch(row -> row.upcomingFlightCount() == 0));
    }

    @Test
    void insert_newRoute_returnsItWithBothAirports() {
        Route route = repository.insert(YYC, YHZ);

        assertTrue(route.id() > 11);
        assertEquals("YYC", route.origin().code());
        assertEquals("Halifax", route.destination().city());
        assertEquals(route, repository.findById(route.id()).orElseThrow());
    }

    @Test
    void insert_existingRoute_throwsDataAccessException() {
        assertThrows(DataAccessException.class, () -> repository.insert(YYC, YVR));
    }

    @Test
    void insert_sameAirport_throwsDataAccessException() {
        assertThrows(DataAccessException.class, () -> repository.insert(YYC, YYC));
    }

    @Test
    void exists_isOneWay() {
        assertTrue(repository.exists(YYC, YVR));
        assertTrue(repository.exists(YVR, YYC));
        assertFalse(repository.exists(YYC, YHZ));
        assertFalse(repository.exists(YHZ, YYC));
    }

    @Test
    void findById_unknownId_returnsEmpty() {
        assertTrue(repository.findById(999).isEmpty());
    }

    private static List<String> codes(List<RouteOverview> routes) {
        return routes.stream()
                .map(row -> row.route().origin().code() + "-" + row.route().destination().code())
                .toList();
    }
}
