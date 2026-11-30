package com.flyres.control;

import static com.flyres.control.FlightManagementController.AIRLINE_ID;
import static com.flyres.control.FlightManagementController.DESTINATION;
import static com.flyres.control.FlightManagementController.MODEL;
import static com.flyres.control.FlightManagementController.ORIGIN;
import static com.flyres.control.FlightManagementController.REGISTRATION;
import static com.flyres.control.FlightManagementController.SEATS_PER_ROW;
import static com.flyres.control.FlightManagementController.SEAT_ROWS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.DataAccessException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.data.DatabaseManager;
import com.flyres.data.TransactionRunner;
import com.flyres.data.sqlite.SqliteAircraftRepository;
import com.flyres.data.sqlite.SqliteAirlineRepository;
import com.flyres.data.sqlite.SqliteAirportRepository;
import com.flyres.data.sqlite.SqliteRouteRepository;
import com.flyres.data.sqlite.SqliteUserRepository;
import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.AircraftOverview;
import com.flyres.domain.flight.AircraftRequest;
import com.flyres.domain.flight.Airline;
import com.flyres.domain.flight.Route;
import com.flyres.domain.flight.RouteOverview;
import com.flyres.domain.user.User;
import com.flyres.repository.RouteRepository;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Runs against the seeded demo data (users: 1 admin, 2 agent, 3 Maya; airlines: 1 AC, 2 WS, 3 F8; aircraft 1–5,
 * all with flights). Seeded dates are relative to today, so the clock is fixed at the moment the test starts.
 */
class FlightManagementControllerTest {

    private static final long AIR_CANADA = 1;
    private static final long WESTJET = 2;
    private static final long C_FDAC = 1;

    private DatabaseManager database;
    private SqliteUserRepository users;
    private FlightManagementController management;
    private User admin;

    @BeforeEach
    void setUp() {
        database = DatabaseManager.forTestingWithSeedData();
        users = new SqliteUserRepository(database);
        Clock now = Clock.fixed(Clock.systemDefaultZone().instant(), Clock.systemDefaultZone().getZone());
        management = new FlightManagementController(new SqliteAircraftRepository(database),
                new SqliteAirlineRepository(database), new SqliteRouteRepository(database),
                new SqliteAirportRepository(database), new TransactionRunner(database), now);
        admin = user(1);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    // ---------- listAircraft, listAirlines ----------

    @Test
    void listAircraft_asAdmin_returnsSeededFleetWithCapacities() {
        List<AircraftOverview> fleet = management.listAircraft(admin);

        assertEquals(5, fleet.size());
        Aircraft a220 = fleet.stream().map(AircraftOverview::aircraft)
                .filter(aircraft -> aircraft.registration().equals("C-FDAC")).findFirst().orElseThrow();
        assertEquals("Airbus A220-300", a220.model());
        assertEquals(100, a220.capacity());
    }

    @Test
    void listAirlines_asAdmin_returnsSeededAirlines() {
        assertEquals(List.of("AC", "F8", "WS").stream().sorted().toList(),
                management.listAirlines(admin).stream().map(Airline::code).sorted().toList());
    }

    @Test
    void listAircraft_asAgent_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> management.listAircraft(user(2)));
        assertThrows(AccessDeniedException.class, () -> management.listAirlines(user(3)));
    }

    // ---------- addAircraft ----------

    @Test
    void addAircraft_valid_creates() {
        Aircraft added = management.addAircraft(admin,
                new AircraftRequest(WESTJET, "C-GABC", "Boeing 737-700", 22, 6));

        assertEquals("C-GABC", added.registration());
        assertEquals("WestJet", added.airline().name());
        assertEquals(132, added.capacity());
        AircraftOverview listed = management.listAircraft(admin).stream()
                .filter(row -> row.aircraft().id() == added.id()).findFirst().orElseThrow();
        assertEquals(0, listed.upcomingFlightCount());
    }

    @Test
    void addAircraft_untrimmedLowerCase_isNormalised() {
        Aircraft added = management.addAircraft(admin,
                new AircraftRequest(WESTJET, "  c-gxyz ", "  Boeing 737-700 ", 22, 6));

        assertEquals("C-GXYZ", added.registration());
        assertEquals("Boeing 737-700", added.model());
    }

    @Test
    void addAircraft_duplicateRegistration_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> management.addAircraft(admin,
                new AircraftRequest(WESTJET, "c-fdac", "Copy", 20, 5)));

        assertEquals(Set.of(REGISTRATION), e.getFieldErrors().keySet());
        assertTrue(e.getFieldErrors().get(REGISTRATION).contains("C-FDAC"));
    }

    @Test
    void addAircraft_badRegistrationPattern_throwsValidationException() {
        for (String registration : List.of("CFDAC", "C-FD", "C-FDACXY", "ABC-FDAC", "C_FDAC")) {
            ValidationException e = assertThrows(ValidationException.class, () -> management.addAircraft(admin,
                    new AircraftRequest(WESTJET, registration, "Model", 20, 5)), registration);
            assertEquals(Set.of(REGISTRATION), e.getFieldErrors().keySet(), registration);
        }
    }

    @Test
    void addAircraft_layoutOutOfRange_throwsValidationException() {
        ValidationException tooFew = assertThrows(ValidationException.class, () -> management.addAircraft(admin,
                new AircraftRequest(WESTJET, "C-GABC", "Model", 0, 11)));
        ValidationException tooMany = assertThrows(ValidationException.class, () -> management.addAircraft(admin,
                new AircraftRequest(WESTJET, "C-GABC", "Model", 61, 0)));

        assertEquals(Set.of(SEAT_ROWS, SEATS_PER_ROW), tooFew.getFieldErrors().keySet());
        assertEquals(Set.of(SEAT_ROWS, SEATS_PER_ROW), tooMany.getFieldErrors().keySet());
    }

    @Test
    void addAircraft_layoutAtTheLimits_succeeds() {
        Aircraft smallest = management.addAircraft(admin, new AircraftRequest(WESTJET, "C-GAA1", "Tiny", 1, 1));
        Aircraft largest = management.addAircraft(admin, new AircraftRequest(WESTJET, "C-GAA2", "Huge", 60, 10));

        assertEquals(1, smallest.capacity());
        assertEquals(600, largest.capacity());
    }

    @Test
    void addAircraft_everythingMissing_reportsEveryFieldAndSavesNothing() {
        ValidationException e = assertThrows(ValidationException.class, () -> management.addAircraft(admin,
                new AircraftRequest(99, " ", null, 0, 0)));

        assertEquals(Set.of(AIRLINE_ID, REGISTRATION, MODEL, SEAT_ROWS, SEATS_PER_ROW), e.getFieldErrors().keySet());
        assertEquals(5, management.listAircraft(admin).size());
    }

    @Test
    void addAircraft_modelTooLong_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> management.addAircraft(admin,
                new AircraftRequest(WESTJET, "C-GABC", "x".repeat(61), 20, 5)));

        assertEquals(Set.of(MODEL), e.getFieldErrors().keySet());
    }

    @Test
    void addAircraft_asAgent_throwsAccessDeniedException() {
        AircraftRequest request = new AircraftRequest(WESTJET, "C-GABC", "Boeing 737-700", 22, 6);

        assertThrows(AccessDeniedException.class, () -> management.addAircraft(user(2), request));
        assertThrows(AccessDeniedException.class, () -> management.addAircraft(user(3), request));
        assertEquals(5, management.listAircraft(admin).size());
    }

    // ---------- updateAircraft ----------

    @Test
    void updateAircraft_layout_updates() throws SQLException {
        int seatsBefore = seatCountOfFlight(1);

        Aircraft updated = management.updateAircraft(admin, C_FDAC,
                new AircraftRequest(AIR_CANADA, "C-FDAC", "Airbus A220-300", 21, 5));

        assertEquals(105, updated.capacity());
        // Existing flights keep the seats generated from the old layout.
        assertEquals(seatsBefore, seatCountOfFlight(1));
    }

    @Test
    void updateAircraft_changeAirlineWithFlights_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> management.updateAircraft(admin,
                C_FDAC, new AircraftRequest(WESTJET, "C-FDAC", "Airbus A220-300", 20, 5)));

        assertEquals(Set.of(AIRLINE_ID), e.getFieldErrors().keySet());
        assertEquals("AC", management.listAircraft(admin).stream().map(AircraftOverview::aircraft)
                .filter(aircraft -> aircraft.id() == C_FDAC).findFirst().orElseThrow().airline().code());
    }

    @Test
    void updateAircraft_changeAirlineWithoutFlights_succeeds() {
        Aircraft fresh = management.addAircraft(admin, new AircraftRequest(WESTJET, "C-GABC", "Boeing 737-700", 22, 6));

        Aircraft moved = management.updateAircraft(admin, fresh.id(),
                new AircraftRequest(AIR_CANADA, "C-GABC", "Boeing 737-700", 22, 6));

        assertEquals("AC", moved.airline().code());
    }

    @Test
    void updateAircraft_registrationOfAnotherAircraft_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> management.updateAircraft(admin,
                C_FDAC, new AircraftRequest(AIR_CANADA, "C-FKAC", "Airbus A220-300", 20, 5)));

        assertEquals(Set.of(REGISTRATION), e.getFieldErrors().keySet());
    }

    @Test
    void updateAircraft_unknownId_throwsNotFoundException() {
        assertThrows(NotFoundException.class, () -> management.updateAircraft(admin, 999,
                new AircraftRequest(AIR_CANADA, "C-NEW1", "Model", 20, 5)));
    }

    @Test
    void updateAircraft_asAgent_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> management.updateAircraft(user(2), C_FDAC,
                new AircraftRequest(AIR_CANADA, "C-FDAC", "Hacked", 20, 5)));
    }

    // ---------- listRoutes, addRoute (FLY-18) ----------

    @Test
    void listRoutes_asAdmin_returnsSeededRoutes() {
        assertEquals(11, management.listRoutes(admin).size());
        assertEquals(7, management.listAirports(admin).size());
    }

    @Test
    void listRoutes_asAgent_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> management.listRoutes(user(2)));
        assertThrows(AccessDeniedException.class, () -> management.listAirports(user(3)));
    }

    @Test
    void addRoute_new_creates() {
        List<Route> created = management.addRoute(admin, "YYC", "YHZ", false);

        assertEquals(List.of("YYC-YHZ"), codes(created));
        assertEquals(12, management.listRoutes(admin).size());
    }

    @Test
    void addRoute_withReturn_createsBoth() {
        List<Route> created = management.addRoute(admin, " yyc ", "yhz", true);

        assertEquals(List.of("YYC-YHZ", "YHZ-YYC"), codes(created));
        assertEquals(13, management.listRoutes(admin).size());
    }

    @Test
    void addRoute_withReturnWhenReturnExists_createsOutboundOnly() {
        // YYZ → YHZ is seeded; YHZ → YYZ is not.
        List<Route> created = management.addRoute(admin, "YHZ", "YYZ", true);

        assertEquals(List.of("YHZ-YYZ"), codes(created));
        assertEquals(12, management.listRoutes(admin).size());
    }

    @Test
    void addRoute_duplicate_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class,
                () -> management.addRoute(admin, "YYC", "YVR", true));

        assertEquals(Map.of(DESTINATION, FlightManagementController.ROUTE_EXISTS), e.getFieldErrors());
        assertEquals(11, management.listRoutes(admin).size());
    }

    @Test
    void addRoute_sameAirport_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class,
                () -> management.addRoute(admin, "YYC", "yyc", false));

        assertEquals(Set.of(DESTINATION), e.getFieldErrors().keySet());
    }

    @Test
    void addRoute_unknownAirport_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class,
                () -> management.addRoute(admin, "XXX", "YHZ", false));

        assertEquals(Set.of(ORIGIN), e.getFieldErrors().keySet());
    }

    @Test
    void addRoute_blankCodes_reportsBothFields() {
        ValidationException e = assertThrows(ValidationException.class,
                () -> management.addRoute(admin, null, " ", false));

        assertEquals(Set.of(ORIGIN, DESTINATION), e.getFieldErrors().keySet());
    }

    @Test
    void addRoute_returnInsertFails_rollsBackTheOutboundRoute() {
        SqliteRouteRepository real = new SqliteRouteRepository(database);
        RouteRepository failingSecondInsert = new RouteRepository() {
            private int inserts;

            @Override
            public List<RouteOverview> findAll(LocalDateTime now) {
                return real.findAll(now);
            }

            @Override
            public Optional<Route> findById(long id) {
                return real.findById(id);
            }

            @Override
            public boolean exists(long originAirportId, long destinationAirportId) {
                return real.exists(originAirportId, destinationAirportId);
            }

            @Override
            public Route insert(long originAirportId, long destinationAirportId) {
                if (++inserts == 2) {
                    throw new DataAccessException("simulated failure", new SQLException("boom"));
                }
                return real.insert(originAirportId, destinationAirportId);
            }
        };
        FlightManagementController failing = new FlightManagementController(new SqliteAircraftRepository(database),
                new SqliteAirlineRepository(database), failingSecondInsert, new SqliteAirportRepository(database),
                new TransactionRunner(database), Clock.systemDefaultZone());

        assertThrows(DataAccessException.class, () -> failing.addRoute(admin, "YYC", "YHZ", true));

        assertFalse(real.exists(1, 7));
        assertEquals(11, management.listRoutes(admin).size());
    }

    @Test
    void addRoute_asAgent_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> management.addRoute(user(2), "YYC", "YHZ", false));
        assertThrows(AccessDeniedException.class, () -> management.addRoute(user(3), "YYC", "YHZ", false));
        assertEquals(11, management.listRoutes(admin).size());
    }

    private static List<String> codes(List<Route> routes) {
        return routes.stream().map(route -> route.origin().code() + "-" + route.destination().code()).toList();
    }

    private int seatCountOfFlight(long flightId) throws SQLException {
        try (var statement = database.getConnection().prepareStatement("SELECT count(*) FROM seats WHERE flight_id = ?")) {
            statement.setLong(1, flightId);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private User user(long id) {
        return users.findById(id).orElseThrow();
    }
}
