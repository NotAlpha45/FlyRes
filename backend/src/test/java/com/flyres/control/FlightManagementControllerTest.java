package com.flyres.control;

import static com.flyres.control.FlightManagementController.AIRLINE_ID;
import static com.flyres.control.FlightManagementController.AIRCRAFT_ID;
import static com.flyres.control.FlightManagementController.ARRIVAL;
import static com.flyres.control.FlightManagementController.DEPARTURE;
import static com.flyres.control.FlightManagementController.DESTINATION;
import static com.flyres.control.FlightManagementController.FLIGHT_NUMBER;
import static com.flyres.control.FlightManagementController.MODEL;
import static com.flyres.control.FlightManagementController.ORIGIN;
import static com.flyres.control.FlightManagementController.PRICE;
import static com.flyres.control.FlightManagementController.REGISTRATION;
import static com.flyres.control.FlightManagementController.ROUTE_ID;
import static com.flyres.control.FlightManagementController.SEATS_PER_ROW;
import static com.flyres.control.FlightManagementController.SEAT_ROWS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.DataAccessException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.data.DatabaseManager;
import com.flyres.data.TransactionRunner;
import com.flyres.data.sqlite.SqliteAircraftRepository;
import com.flyres.data.sqlite.SqliteAirlineRepository;
import com.flyres.data.sqlite.SqliteAirportRepository;
import com.flyres.data.sqlite.SqliteFlightRepository;
import com.flyres.data.sqlite.SqlitePaymentRepository;
import com.flyres.data.sqlite.SqliteReservationRepository;
import com.flyres.data.sqlite.SqliteRouteRepository;
import com.flyres.data.sqlite.SqliteSeatRepository;
import com.flyres.data.sqlite.SqliteUserRepository;
import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.AircraftOverview;
import com.flyres.domain.flight.AircraftRequest;
import com.flyres.domain.booking.ArchiveImpact;
import com.flyres.domain.booking.PaymentStatus;
import com.flyres.domain.booking.ReservationStatus;
import com.flyres.domain.flight.Airline;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.FlightRequest;
import com.flyres.domain.flight.FlightStatus;
import com.flyres.domain.flight.FlightStatusFilter;
import com.flyres.domain.flight.FlightSummary;
import com.flyres.domain.flight.FlightUpdate;
import com.flyres.domain.flight.Route;
import com.flyres.domain.flight.RouteOverview;
import com.flyres.domain.flight.Seat;
import com.flyres.domain.flight.SeatAvailability;
import com.flyres.domain.user.User;
import com.flyres.repository.PaymentRepository;
import com.flyres.repository.RouteRepository;
import com.flyres.repository.SeatRepository;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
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
    private SqliteFlightRepository flights;
    private SqliteSeatRepository seats;
    private SqliteReservationRepository reservations;
    private SqlitePaymentRepository payments;
    private Clock now;
    private FlightManagementController management;
    private User admin;

    @BeforeEach
    void setUp() {
        database = DatabaseManager.forTestingWithSeedData();
        users = new SqliteUserRepository(database);
        flights = new SqliteFlightRepository(database);
        seats = new SqliteSeatRepository(database);
        reservations = new SqliteReservationRepository(database, flights);
        payments = new SqlitePaymentRepository(database);
        now = Clock.fixed(Clock.systemDefaultZone().instant(), Clock.systemDefaultZone().getZone());
        management = new FlightManagementController(new SqliteAircraftRepository(database),
                new SqliteAirlineRepository(database), new SqliteRouteRepository(database),
                new SqliteAirportRepository(database), flights, seats, reservations,
                new PaymentController(payments, now), new TransactionRunner(database), now);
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
                flights, seats, reservations, new PaymentController(payments, now), new TransactionRunner(database),
                Clock.systemDefaultZone());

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

    // ---------- createFlight, updateFlight, listFlights (FLY-19) ----------
    // Seeded flights used here: AC211 (id 1) and AC214 (id 2) on C-FDAC tomorrow 07:00 and 18:00–19:30;
    // F8603 (id 16) on C-FLFA, archived, day +9 06:45–10:40. C-GWSA (id 3) has no flight tomorrow.

    private static final long YYC_YVR = 1;
    private static final long C_GWSA = 3;
    private static final long C_FLFA = 5;

    private LocalDateTime tomorrowAt(int hour, int minute) {
        return LocalDate.now(now).plusDays(1).atTime(hour, minute);
    }

    private FlightRequest ws205() {
        return new FlightRequest("WS205", YYC_YVR, C_GWSA, tomorrowAt(14, 0), tomorrowAt(15, 30), 19900);
    }

    @Test
    void createFlight_valid_createsFlightAndAllSeats() {
        Flight created = management.createFlight(admin, ws205());

        assertEquals("WS205", created.getFlightNumber());
        assertEquals("YYC", created.getRoute().origin().code());
        assertEquals(FlightStatus.SCHEDULED, created.getStatus());
        List<SeatAvailability> seatMap = seats.findByFlight(created.getId());
        assertEquals(150, seatMap.size());
        assertEquals("1A", seatMap.get(0).seat().label());
        assertEquals("25F", seatMap.get(149).seat().label());
        FlightSummary found = flights.search("YYC", "YVR", tomorrowAt(0, 0), tomorrowAt(23, 59), "WS").stream()
                .filter(summary -> summary.flight().getId() == created.getId()).findFirst().orElseThrow();
        assertEquals(150, found.availableSeats());
        assertEquals(19900, found.flight().getPriceCents());
    }

    @Test
    void createFlight_lowerCaseNumberAndSeconds_areNormalised() {
        Flight created = management.createFlight(admin, new FlightRequest(" ws205 ", YYC_YVR, C_GWSA,
                tomorrowAt(14, 0).plusSeconds(42), tomorrowAt(15, 30), 19900));

        assertEquals("WS205", created.getFlightNumber());
        assertEquals(tomorrowAt(14, 0), created.getDepartureTime());
    }

    @Test
    void createFlight_redEye_succeeds() {
        Flight created = management.createFlight(admin, new FlightRequest("WS207", YYC_YVR, C_GWSA,
                tomorrowAt(23, 30), tomorrowAt(23, 30).plusHours(2), 19900));

        assertEquals(tomorrowAt(23, 30).plusHours(2), created.getArrivalTime());
    }

    @Test
    void createFlight_prefixMismatch_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> management.createFlight(admin,
                new FlightRequest("AC999", YYC_YVR, C_GWSA, tomorrowAt(14, 0), tomorrowAt(15, 30), 19900)));

        assertEquals(Set.of(FLIGHT_NUMBER), e.getFieldErrors().keySet());
        assertTrue(e.getFieldErrors().get(FLIGHT_NUMBER).contains("WS"));
    }

    @Test
    void createFlight_badNumberPattern_throwsValidationException() {
        for (String number : List.of("", "W205", "WS12345", "WS-205", "WSX05")) {
            ValidationException e = assertThrows(ValidationException.class, () -> management.createFlight(admin,
                    new FlightRequest(number, YYC_YVR, C_GWSA, tomorrowAt(14, 0), tomorrowAt(15, 30), 19900)),
                    number);
            assertEquals(Set.of(FLIGHT_NUMBER), e.getFieldErrors().keySet(), number);
        }
    }

    @Test
    void createFlight_arrivalBeforeDeparture_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> management.createFlight(admin,
                new FlightRequest("WS205", YYC_YVR, C_GWSA, tomorrowAt(14, 0), tomorrowAt(14, 0), 19900)));

        assertEquals(Set.of(ARRIVAL), e.getFieldErrors().keySet());
    }

    @Test
    void createFlight_longerThan20Hours_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> management.createFlight(admin,
                new FlightRequest("WS205", YYC_YVR, C_GWSA, tomorrowAt(1, 0), tomorrowAt(21, 1), 19900)));

        assertEquals(Set.of(ARRIVAL), e.getFieldErrors().keySet());
    }

    @Test
    void createFlight_pastDeparture_throwsValidationException() {
        LocalDateTime past = LocalDateTime.now(now).minusHours(1);
        ValidationException e = assertThrows(ValidationException.class, () -> management.createFlight(admin,
                new FlightRequest("WS205", YYC_YVR, C_GWSA, past, past.plusHours(2), 19900)));

        assertEquals(Set.of(DEPARTURE), e.getFieldErrors().keySet());
    }

    @Test
    void createFlight_priceOutOfRange_throwsValidationException() {
        for (long price : List.of(0L, -100L, 1_000_001L)) {
            ValidationException e = assertThrows(ValidationException.class, () -> management.createFlight(admin,
                    new FlightRequest("WS205", YYC_YVR, C_GWSA, tomorrowAt(14, 0), tomorrowAt(15, 30), price)));
            assertEquals(Set.of(PRICE), e.getFieldErrors().keySet(), String.valueOf(price));
        }
    }

    @Test
    void createFlight_unknownRouteAndAircraft_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> management.createFlight(admin,
                new FlightRequest("WS205", 999, 999, tomorrowAt(14, 0), tomorrowAt(15, 30), 19900)));

        assertEquals(Set.of(ROUTE_ID, AIRCRAFT_ID), e.getFieldErrors().keySet());
    }

    @Test
    void createFlight_aircraftOverlap_throwsValidationException() {
        // C-FDAC flies AC214 tomorrow 18:00–19:30.
        ValidationException e = assertThrows(ValidationException.class, () -> management.createFlight(admin,
                new FlightRequest("AC990", YYC_YVR, C_FDAC, tomorrowAt(18, 30), tomorrowAt(20, 0), 18900)));

        assertEquals(Map.of(AIRCRAFT_ID, "C-FDAC is already flying AC214 at that time."), e.getFieldErrors());
    }

    @Test
    void createFlight_touchingButNotOverlapping_succeeds() {
        // AC214 lands at 19:30; a flight departing exactly then doesn't overlap [18:00, 19:30).
        Flight created = management.createFlight(admin, new FlightRequest("AC990", YYC_YVR, C_FDAC,
                tomorrowAt(19, 30), tomorrowAt(21, 0), 18900));

        assertEquals("AC990", created.getFlightNumber());
    }

    @Test
    void createFlight_overlapWithArchivedFlight_succeeds() {
        Flight archived = flights.findById(16).orElseThrow();

        Flight created = management.createFlight(admin, new FlightRequest("F8650", 3, C_FLFA,
                archived.getDepartureTime().plusMinutes(15), archived.getArrivalTime(), 21900));

        assertEquals(C_FLFA, created.getAircraft().id());
    }

    @Test
    void createFlight_duplicateNumberAndDeparture_throwsValidationException() {
        // AC211 departs tomorrow at 07:00 on C-FDAC; the same number and time on C-FKAC is refused.
        ValidationException e = assertThrows(ValidationException.class, () -> management.createFlight(admin,
                new FlightRequest("AC211", YYC_YVR, 2, tomorrowAt(7, 0), tomorrowAt(8, 30), 18900)));

        assertEquals(Set.of(DEPARTURE), e.getFieldErrors().keySet());
    }

    @Test
    void createFlight_sameNumberOtherDay_succeeds() {
        Flight created = management.createFlight(admin, new FlightRequest("AC211", YYC_YVR, 2,
                tomorrowAt(7, 0).plusDays(1), tomorrowAt(8, 30).plusDays(1), 18900));

        assertEquals("AC211", created.getFlightNumber());
    }

    @Test
    void createFlight_seatInsertFails_rollsBack() {
        SeatRepository failingSeats = new SeatRepository() {
            @Override
            public List<SeatAvailability> findByFlight(long flightId) {
                return seats.findByFlight(flightId);
            }

            @Override
            public Optional<Seat> findById(long seatId) {
                return seats.findById(seatId);
            }

            @Override
            public int insertForFlight(long flightId, int seatRows, int seatsPerRow) {
                throw new DataAccessException("simulated failure", new SQLException("boom"));
            }
        };
        FlightManagementController failing = new FlightManagementController(new SqliteAircraftRepository(database),
                new SqliteAirlineRepository(database), new SqliteRouteRepository(database),
                new SqliteAirportRepository(database), flights, failingSeats, reservations,
                new PaymentController(payments, now), new TransactionRunner(database), now);

        assertThrows(DataAccessException.class, () -> failing.createFlight(admin, ws205()));

        assertFalse(flights.existsByNumberAndDeparture("WS205", tomorrowAt(14, 0), null));
    }

    @Test
    void createFlight_asAgent_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> management.createFlight(user(2), ws205()));
        assertThrows(AccessDeniedException.class, () -> management.createFlight(user(3), ws205()));
        assertFalse(flights.existsByNumberAndDeparture("WS205", tomorrowAt(14, 0), null));
    }

    @Test
    void updateFlight_price_doesNotChangeExistingReservations() throws SQLException {
        Map<String, Long> before = reservationAmounts();
        Flight ac211 = flights.findById(1).orElseThrow();

        Flight updated = management.updateFlight(admin, 1,
                new FlightUpdate(ac211.getDepartureTime(), ac211.getArrivalTime(), 25900));

        assertEquals(25900, updated.getPriceCents());
        assertEquals(before, reservationAmounts());
    }

    @Test
    void updateFlight_newTimes_updates() {
        Flight updated = management.updateFlight(admin, 1,
                new FlightUpdate(tomorrowAt(8, 0), tomorrowAt(9, 45), 18900));

        assertEquals(tomorrowAt(8, 0), updated.getDepartureTime());
        assertEquals(tomorrowAt(9, 45), updated.getArrivalTime());
        assertEquals("AC211", updated.getFlightNumber());
    }

    @Test
    void updateFlight_ownTimesUnchanged_doesNotOverlapItself() {
        Flight ac214 = flights.findById(2).orElseThrow();

        Flight updated = management.updateFlight(admin, 2,
                new FlightUpdate(ac214.getDepartureTime(), ac214.getArrivalTime(), 20900));

        assertEquals(20900, updated.getPriceCents());
    }

    @Test
    void updateFlight_intoAnotherFlightsSlot_throwsValidationException() {
        // Moving AC211 into AC214's slot on the same aircraft.
        ValidationException e = assertThrows(ValidationException.class, () -> management.updateFlight(admin, 1,
                new FlightUpdate(tomorrowAt(18, 0), tomorrowAt(19, 0), 18900)));

        assertEquals(Set.of(AIRCRAFT_ID), e.getFieldErrors().keySet());
    }

    @Test
    void updateFlight_departed_throwsBookingException() {
        Clock later = Clock.offset(now, java.time.Duration.ofDays(30));
        FlightManagementController inAMonth = new FlightManagementController(new SqliteAircraftRepository(database),
                new SqliteAirlineRepository(database), new SqliteRouteRepository(database),
                new SqliteAirportRepository(database), flights, seats, reservations,
                new PaymentController(payments, later), new TransactionRunner(database), later);

        BookingException e = assertThrows(BookingException.class, () -> inAMonth.updateFlight(admin, 1,
                new FlightUpdate(tomorrowAt(7, 0).plusDays(40), tomorrowAt(8, 30).plusDays(40), 18900)));

        assertEquals(FlightManagementController.FLIGHT_NOT_EDITABLE, e.getMessage());
    }

    @Test
    void updateFlight_archived_throwsBookingException() {
        Flight archived = flights.findById(16).orElseThrow();

        assertThrows(BookingException.class, () -> management.updateFlight(admin, 16,
                new FlightUpdate(archived.getDepartureTime(), archived.getArrivalTime(), 1000)));
    }

    @Test
    void updateFlight_unknownId_throwsNotFoundException() {
        assertThrows(NotFoundException.class, () -> management.updateFlight(admin, 999,
                new FlightUpdate(tomorrowAt(8, 0), tomorrowAt(9, 0), 18900)));
    }

    @Test
    void updateFlight_asAgent_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> management.updateFlight(user(2), 1,
                new FlightUpdate(tomorrowAt(8, 0), tomorrowAt(9, 0), 100)));
        assertEquals(18900, flights.findById(1).orElseThrow().getPriceCents());
    }

    @Test
    void listFlights_allStatuses_includesArchivedAndSortsByDeparture() {
        LocalDate today = LocalDate.now(now);

        List<FlightSummary> all = management.listFlights(admin, today, today.plusDays(30), FlightStatusFilter.ALL);
        List<FlightSummary> archived = management.listFlights(admin, today, today.plusDays(30),
                FlightStatusFilter.ARCHIVED);
        List<FlightSummary> scheduled = management.listFlights(admin, today, today.plusDays(30),
                FlightStatusFilter.SCHEDULED);

        assertEquals(17, all.size());
        assertEquals(List.of("F8603"), archived.stream().map(s -> s.flight().getFlightNumber()).toList());
        assertEquals(16, scheduled.size());
        List<LocalDateTime> departures = all.stream().map(s -> s.flight().getDepartureTime()).toList();
        assertEquals(departures.stream().sorted().toList(), departures);
    }

    @Test
    void listFlights_departed_derivedFromTheClock() {
        Clock later = Clock.offset(now, java.time.Duration.ofDays(3));
        FlightManagementController inThreeDays = new FlightManagementController(
                new SqliteAircraftRepository(database), new SqliteAirlineRepository(database),
                new SqliteRouteRepository(database), new SqliteAirportRepository(database), flights, seats,
                reservations, new PaymentController(payments, later), new TransactionRunner(database), later);
        LocalDate today = LocalDate.now(now);

        List<FlightSummary> departed = inThreeDays.listFlights(admin, today, today.plusDays(30),
                FlightStatusFilter.DEPARTED);

        assertTrue(departed.stream().allMatch(s -> s.flight().isDeparted(later)));
        assertTrue(departed.stream().anyMatch(s -> s.flight().getFlightNumber().equals("AC211")));
    }

    @Test
    void listFlights_bookedSeats_countConfirmedReservations() {
        LocalDate today = LocalDate.now(now);

        FlightSummary ws101 = management.listFlights(admin, today, today.plusDays(3), FlightStatusFilter.ALL).stream()
                .filter(s -> s.flight().getId() == 3).findFirst().orElseThrow();

        assertEquals(150, ws101.seatCount());
        assertEquals(2, ws101.bookedSeats());
    }

    @Test
    void listFlights_toBeforeFrom_throwsValidationException() {
        LocalDate today = LocalDate.now(now);

        ValidationException e = assertThrows(ValidationException.class,
                () -> management.listFlights(admin, today, today.minusDays(1), FlightStatusFilter.ALL));

        assertEquals(Set.of(FlightManagementController.TO), e.getFieldErrors().keySet());
    }

    @Test
    void listFlights_asAgent_throwsAccessDeniedException() {
        LocalDate today = LocalDate.now(now);

        assertThrows(AccessDeniedException.class,
                () -> management.listFlights(user(2), today, today, FlightStatusFilter.ALL));
    }

    // ---------- archiveFlight (FLY-20) ----------

    @Test
    void previewArchive_confirmedReservations_countsAndTotalsRefund() {
        ArchiveImpact impact = management.previewArchive(admin, 3);

        assertEquals(2, impact.reservationsToCancel());
        assertEquals(65800, impact.refundTotalCents());
    }

    @Test
    void archiveFlight_withReservations_cancelsAndRefundsAll() {
        ArchiveImpact impact = management.archiveFlight(admin, 3);

        assertEquals(2, impact.reservationsToCancel());
        assertEquals(65800, impact.refundTotalCents());
        assertEquals(FlightStatus.ARCHIVED, flights.findById(3).orElseThrow().getStatus());
        assertEquals(ReservationStatus.CANCELLED, reservations.findById(1).orElseThrow().getStatus());
        assertEquals(ReservationStatus.CANCELLED, reservations.findById(3).orElseThrow().getStatus());
        assertEquals(PaymentStatus.REFUNDED,
                payments.findByReservationId(1).orElseThrow().getStatus());
        assertEquals(PaymentStatus.REFUNDED,
                payments.findByReservationId(3).orElseThrow().getStatus());
    }

    @Test
    void archiveFlight_noReservations_archives() {
        ArchiveImpact impact = management.archiveFlight(admin, 4);

        assertEquals(new ArchiveImpact(0, 0), impact);
        assertEquals(FlightStatus.ARCHIVED, flights.findById(4).orElseThrow().getStatus());
    }

    @Test
    void archiveFlight_alreadyArchived_throwsBookingException() {
        BookingException failure = assertThrows(BookingException.class,
                () -> management.archiveFlight(admin, 16));

        assertEquals("This flight is already removed.", failure.getMessage());
    }

    @Test
    void archiveFlight_departedLeavesConfirmedTripsUntouched() {
        Clock later = Clock.offset(now, java.time.Duration.ofDays(30));
        FlightManagementController inAMonth = new FlightManagementController(
                new SqliteAircraftRepository(database), new SqliteAirlineRepository(database),
                new SqliteRouteRepository(database), new SqliteAirportRepository(database), flights, seats,
                reservations, new PaymentController(payments, later), new TransactionRunner(database), later);

        ArchiveImpact impact = inAMonth.archiveFlight(admin, 3);

        assertEquals(new ArchiveImpact(0, 0), impact);
        assertEquals(FlightStatus.ARCHIVED, flights.findById(3).orElseThrow().getStatus());
        assertEquals(ReservationStatus.CONFIRMED, reservations.findById(1).orElseThrow().getStatus());
        assertEquals(ReservationStatus.CONFIRMED, reservations.findById(3).orElseThrow().getStatus());
        assertEquals(PaymentStatus.COMPLETED,
                payments.findByReservationId(1).orElseThrow().getStatus());
        assertEquals(PaymentStatus.COMPLETED,
                payments.findByReservationId(3).orElseThrow().getStatus());
    }

    @Test
    void archiveFlight_failureMidway_rollsBackEverything() {
        int[] refundCalls = {0};
        PaymentRepository failingPayments = new PaymentRepository() {
            @Override
            public com.flyres.domain.booking.Payment insert(long reservationId,
                                                             com.flyres.domain.booking.Payment payment) {
                return payments.insert(reservationId, payment);
            }

            @Override
            public Optional<com.flyres.domain.booking.Payment> findByReservationId(long reservationId) {
                return payments.findByReservationId(reservationId);
            }

            @Override
            public void markRefunded(long reservationId, java.time.LocalDateTime at) {
                refundCalls[0]++;
                if (refundCalls[0] == 2) {
                    throw new DataAccessException("simulated refund failure", new SQLException("boom"));
                }
                payments.markRefunded(reservationId, at);
            }

            @Override
            public java.util.List<com.flyres.domain.booking.PaymentRecord> findRecordsByCustomer(long customerId) {
                return payments.findRecordsByCustomer(customerId);
            }
        };
        FlightManagementController failing = new FlightManagementController(
                new SqliteAircraftRepository(database), new SqliteAirlineRepository(database),
                new SqliteRouteRepository(database), new SqliteAirportRepository(database), flights, seats,
                reservations, new PaymentController(failingPayments, now), new TransactionRunner(database), now);

        assertThrows(DataAccessException.class, () -> failing.archiveFlight(admin, 3));

        assertEquals(FlightStatus.SCHEDULED, flights.findById(3).orElseThrow().getStatus());
        assertEquals(ReservationStatus.CONFIRMED, reservations.findById(1).orElseThrow().getStatus());
        assertEquals(ReservationStatus.CONFIRMED, reservations.findById(3).orElseThrow().getStatus());
        assertEquals(PaymentStatus.COMPLETED,
                payments.findByReservationId(1).orElseThrow().getStatus());
        assertEquals(PaymentStatus.COMPLETED,
                payments.findByReservationId(3).orElseThrow().getStatus());
    }

    @Test
    void archiveFlight_skipsAlreadyCancelled() {
        java.time.LocalDateTime earlier = java.time.LocalDateTime.now(now).minusDays(1).withNano(0);
        reservations.markCancelled(1, earlier);
        payments.markRefunded(1, earlier);
        long remaining = reservations.findById(3).orElseThrow().getAmountCents();

        ArchiveImpact impact = management.archiveFlight(admin, 3);

        assertEquals(new ArchiveImpact(1, remaining), impact);
        assertEquals(Optional.of(earlier), reservations.findById(1).orElseThrow().getCancelledAt());
        assertEquals(Optional.of(earlier), payments.findByReservationId(1).orElseThrow().getRefundedAt());
        assertEquals(ReservationStatus.CANCELLED, reservations.findById(3).orElseThrow().getStatus());
        assertEquals(PaymentStatus.REFUNDED, payments.findByReservationId(3).orElseThrow().getStatus());
    }

    @Test
    void archiveFlight_unknownFlight_throwsNotFoundException() {
        assertThrows(NotFoundException.class, () -> management.archiveFlight(admin, 9999));
    }

    @Test
    void previewArchive_asAgent_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> management.previewArchive(user(2), 3));
    }

    @Test
    void archiveFlight_asAgent_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> management.archiveFlight(user(2), 3));
    }

    private Map<String, Long> reservationAmounts() throws SQLException {
        Map<String, Long> amounts = new java.util.TreeMap<>();
        try (var statement = database.getConnection().createStatement();
             var rows = statement.executeQuery("SELECT confirmation_code, amount_cents FROM reservations")) {
            while (rows.next()) {
                amounts.put(rows.getString(1), rows.getLong(2));
            }
        }
        return amounts;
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
