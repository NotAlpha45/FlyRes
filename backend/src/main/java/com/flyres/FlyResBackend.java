package com.flyres;

import com.flyres.common.security.PasswordHasher;
import com.flyres.control.AuthenticationController;
import com.flyres.control.BookingController;
import com.flyres.control.CustomerManagementController;
import com.flyres.control.FlightManagementController;
import com.flyres.control.FlightSearchController;
import com.flyres.control.PaymentController;
import com.flyres.control.PromotionController;
import com.flyres.control.strategy.RandomPromotionSelector;
import com.flyres.data.DatabaseManager;
import com.flyres.data.TransactionRunner;
import com.flyres.data.sqlite.SqliteAircraftRepository;
import com.flyres.data.sqlite.SqliteAirlineRepository;
import com.flyres.data.sqlite.SqliteAirportRepository;
import com.flyres.data.sqlite.SqliteFlightRepository;
import com.flyres.data.sqlite.SqlitePaymentRepository;
import com.flyres.data.sqlite.SqlitePromotionRepository;
import com.flyres.data.sqlite.SqliteReservationRepository;
import com.flyres.data.sqlite.SqliteRouteRepository;
import com.flyres.data.sqlite.SqliteSeatRepository;
import com.flyres.data.sqlite.SqliteUserRepository;
import com.flyres.repository.AirlineRepository;
import com.flyres.repository.AirportRepository;
import com.flyres.repository.FlightRepository;
import com.flyres.repository.PaymentRepository;
import com.flyres.repository.PromotionRepository;
import com.flyres.repository.ReservationRepository;
import com.flyres.repository.SeatRepository;
import com.flyres.repository.UserRepository;
import java.security.SecureRandom;
import java.time.Clock;

/**
 * Facade over the backend and the UI's only entry point.
 * <p>
 * Wires the SQLite repository implementations into the control classes through their constructors.
 * Controls are added here as their issues are implemented.
 */
public final class FlyResBackend implements AutoCloseable {

    private final DatabaseManager database;
    private final AuthenticationController authentication;
    private final FlightSearchController flightSearch;
    private final PaymentController payments;
    private final BookingController booking;
    private final CustomerManagementController customers;
    private final FlightManagementController flightManagement;
    private final PromotionController promotions;

    /** Builds the backend on the given database with the system clock. */
    public FlyResBackend(DatabaseManager database) {
        this(database, Clock.systemDefaultZone());
    }

    /** Builds the backend on the given database; tests pass {@link DatabaseManager#forTesting()} and a fixed clock. */
    public FlyResBackend(DatabaseManager database, Clock clock) {
        this.database = database;

        UserRepository users = new SqliteUserRepository(database);
        FlightRepository flights = new SqliteFlightRepository(database);
        SeatRepository seats = new SqliteSeatRepository(database);
        AirportRepository airports = new SqliteAirportRepository(database);
        AirlineRepository airlines = new SqliteAirlineRepository(database);

        PasswordHasher hasher = new PasswordHasher();
        this.authentication = new AuthenticationController(users, hasher, clock);
        this.flightSearch = new FlightSearchController(flights, seats, airports, airlines, clock);
        PaymentRepository paymentRecords = new SqlitePaymentRepository(database);
        this.payments = new PaymentController(paymentRecords, clock);
        ReservationRepository reservations = new SqliteReservationRepository(database, flights);
        PromotionRepository promotionRepository = new SqlitePromotionRepository(database);
        this.booking = new BookingController(reservations, seats, flights, users, payments,
                new TransactionRunner(database), clock, new SecureRandom(), promotionRepository);
        this.customers = new CustomerManagementController(users, reservations, paymentRecords, hasher, clock,
                new SecureRandom());
        this.flightManagement = new FlightManagementController(new SqliteAircraftRepository(database), airlines,
                new SqliteRouteRepository(database), airports, flights, seats, reservations, paymentRecords,
                new TransactionRunner(database), clock);
        this.promotions = new PromotionController(promotionRepository, new TransactionRunner(database), clock,
                new RandomPromotionSelector(new SecureRandom()));
    }

    /** Builds the backend on the shared production database. */
    public static FlyResBackend create() {
        return new FlyResBackend(DatabaseManager.getInstance());
    }

    /** Login and customer registration. */
    public AuthenticationController authentication() {
        return authentication;
    }

    /** Flight search and flight details (seat map). */
    public FlightSearchController flightSearch() {
        return flightSearch;
    }

    /** Simulated card payments. */
    public PaymentController payments() {
        return payments;
    }

    /** Flight booking, trips, cancellation and seat changes, for customers and for agents on their behalf. */
    public BookingController booking() {
        return booking;
    }

    /** Agent customer management: find, view, create and edit customer profiles. */
    public CustomerManagementController customers() {
        return customers;
    }

    /** Administrator flight management: aircraft, routes and flights. */
    public FlightManagementController flightManagement() {
        return flightManagement;
    }

    /** Administrator promotion management. */
    public PromotionController promotions() {
        return promotions;
    }

    /** Releases the database connection. */
    @Override
    public void close() {
        database.close();
    }
}
