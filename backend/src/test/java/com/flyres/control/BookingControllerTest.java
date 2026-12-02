package com.flyres.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.data.DatabaseManager;
import com.flyres.data.TransactionRunner;
import com.flyres.control.strategy.RandomPromotionSelector;
import com.flyres.data.sqlite.SqliteAirportRepository;
import com.flyres.data.sqlite.SqliteFlightRepository;
import com.flyres.data.sqlite.SqlitePaymentRepository;
import com.flyres.data.sqlite.SqlitePromotionRepository;
import com.flyres.data.sqlite.SqliteReservationRepository;
import com.flyres.data.sqlite.SqliteSeatRepository;
import com.flyres.data.sqlite.SqliteUserRepository;
import com.flyres.domain.booking.BookingConfirmation;
import com.flyres.domain.booking.BookingRequest;
import com.flyres.domain.booking.MyTrips;
import com.flyres.domain.booking.PassengerEntry;
import com.flyres.domain.booking.PaymentDetails;
import com.flyres.domain.booking.PaymentStatus;
import com.flyres.domain.booking.Reservation;
import com.flyres.domain.booking.ReservationDetails;
import com.flyres.domain.booking.ReservationStatus;
import com.flyres.domain.booking.ReservationSummary;
import com.flyres.domain.flight.Seat;
import com.flyres.domain.flight.SeatAvailability;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.domain.user.UserFactory;
import com.flyres.fixtures.FlightFixture;
import com.flyres.repository.PaymentRepository;
import com.flyres.repository.ReservationRepository;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BookingControllerTest {

    private static final User CUSTOMER = user(Role.CUSTOMER, 1);
    private static final User OTHER_CUSTOMER = user(Role.CUSTOMER, 2);
    private static final User ADMIN = user(Role.ADMIN, 3);
    /** Inserted by setUp, with a second customer, so an agent can act on their behalf (FLY-15). */
    private static final User AGENT = user(Role.AGENT, 10);
    private static final long SECOND_CUSTOMER_ID = 11;

    private DatabaseManager database;
    private SqliteSeatRepository seats;
    private SqlitePaymentRepository paymentRepository;
    private ReservationRepository reservations;
    private SqliteUserRepository users;
    private BookingController booking;
    private PromotionController promotions;

    private static User user(Role role, long id) {
        return UserFactory.create(role, id, role.name().toLowerCase() + "@example.com", "Test", role.displayName(),
                null, LocalDateTime.of(2030, 1, 1, 0, 0));
    }

    @BeforeEach
    void setUp() throws SQLException {
        database = DatabaseManager.forTesting();
        FlightFixture.insert(database.getConnection());
        try (var statement = database.getConnection().createStatement()) {
            statement.execute("""
                    INSERT INTO users (id, role, email, password_hash, password_salt, first_name, last_name, created_at)
                    VALUES (10, 'AGENT', 'agent@example.com', 'hash', 'salt', 'Test', 'Agent', '2030-01-01T00:00:00'),
                           (11, 'CUSTOMER', 'second@example.com', 'hash', 'salt', 'Second', 'Customer',
                            '2030-01-01T00:00:00')""");
        }
        users = new SqliteUserRepository(database);
        SqliteFlightRepository flights = new SqliteFlightRepository(database);
        seats = new SqliteSeatRepository(database);
        paymentRepository = new SqlitePaymentRepository(database);
        reservations = new SqliteReservationRepository(database, flights);
        PaymentController payments = new PaymentController(paymentRepository, FlightFixture.NOW);
        promotions = new PromotionController(new SqlitePromotionRepository(database),
                new SqliteAirportRepository(database), new TransactionRunner(database), FlightFixture.NOW,
                new RandomPromotionSelector(new Random(3)));
        booking = new BookingController(reservations, seats, flights, users, payments, promotions,
                new TransactionRunner(database), FlightFixture.NOW, new Random(12));
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    // ---------- listPassengers (FLY-16) ----------

    private static User scheduleAgent() {
        return user(Role.AGENT, 5);
    }

    private static List<String> seatLabels(List<PassengerEntry> passengers) {
        return passengers.stream().map(PassengerEntry::seatLabel).toList();
    }

    @Test
    void listPassengers_flightWithBookings_returnsConfirmedOnlySortedBySeat() throws SQLException {
        FlightFixture.insertReservation(database.getConnection(), "PAX3A1", FlightFixture.WS200, "3A", "CONFIRMED");
        FlightFixture.insertReservation(database.getConnection(), "PAX1B1", FlightFixture.WS200, "1B", "CONFIRMED");
        FlightFixture.insertReservation(database.getConnection(), "PAX2A1", FlightFixture.WS200, "2A", "CONFIRMED");
        FlightFixture.insertReservation(database.getConnection(), "PAX1AC", FlightFixture.WS200, "1A", "CANCELLED");

        List<PassengerEntry> passengers = booking.listPassengers(scheduleAgent(), FlightFixture.WS200);

        assertEquals(List.of("1B", "2A", "3A"), seatLabels(passengers));
        PassengerEntry first = passengers.get(0);
        assertEquals("Test Customer", first.customerName());
        assertEquals("test@example.com", first.email());
        assertEquals("PAX1B1", first.confirmationCode());
    }

    @Test
    void listPassengers_asAdmin_returnsConfirmedPassengers() {
        List<PassengerEntry> passengers = booking.listPassengers(ADMIN, FlightFixture.AC104);

        assertEquals(List.of("1A"), seatLabels(passengers));
        assertEquals("CONF01", passengers.get(0).confirmationCode());
    }

    @Test
    void listPassengers_flightWithoutBookings_returnsEmpty() {
        assertTrue(booking.listPassengers(scheduleAgent(), FlightFixture.WS300).isEmpty());
    }

    @Test
    void listPassengers_unknownFlight_throwsNotFoundException() {
        assertThrows(NotFoundException.class, () -> booking.listPassengers(scheduleAgent(), 999));
    }

    @Test
    void listPassengers_asCustomer_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> booking.listPassengers(CUSTOMER, FlightFixture.AC104));
        assertThrows(AccessDeniedException.class, () -> booking.listPassengers(null, FlightFixture.AC104));
    }

    @Test
    void book_validRequest_createsConfirmedReservationAndPayment() {
        Seat seat = freeSeat(FlightFixture.WS200);

        Reservation saved = book(CUSTOMER, FlightFixture.WS200, seat, 15900, approvedCard());

        assertTrue(saved.getId() > 0);
        assertTrue(saved.getConfirmationCode().matches("[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{6}"));
        assertEquals(ReservationStatus.CONFIRMED, saved.getStatus());
        assertEquals(15900, saved.getAmountCents());
        assertEquals("WS200", saved.getFlight().getFlightNumber());
        assertTrue(seats.findByFlight(FlightFixture.WS200).stream()
                .filter(availability -> availability.seat().id() == seat.id())
                .allMatch(SeatAvailability::taken));
        var payment = paymentRepository.findByReservationId(saved.getId()).orElseThrow();
        assertEquals(PaymentStatus.COMPLETED, payment.getStatus());
        assertEquals("4242", payment.getCardLast4());
        assertEquals(15900, payment.getAmountCents());
    }

    @Test
    void book_returnsTheRecordedPayment() {
        Seat seat = freeSeat(FlightFixture.WS200);

        BookingConfirmation confirmation = bookWithPayment(CUSTOMER, FlightFixture.WS200, seat, 15900,
                new PaymentDetails("Maya Patel", "4242-4242-4242-4242", YearMonth.of(2030, 4), "123"));

        assertTrue(confirmation.payment().getId() > 0);
        assertEquals(confirmation.reservation().getId(), confirmation.payment().getReservationId());
        assertEquals("4242", confirmation.payment().getCardLast4());
    }

    @Test
    void book_seatAlreadyTaken_throwsBookingException() {
        Seat seat = seats.findByFlight(FlightFixture.AC104).stream()
                .filter(SeatAvailability::taken).findFirst().orElseThrow().seat();

        BookingException failure = assertThrows(BookingException.class,
                () -> book(CUSTOMER, FlightFixture.AC104, seat, 18900, approvedCard()));

        assertTrue(failure.getMessage().contains("Seat 1A was just taken"));
    }

    @Test
    void book_declinedCard_persistsNothing() throws SQLException {
        Seat seat = freeSeat(FlightFixture.WS200);
        PaymentDetails declined = new PaymentDetails("Maya Patel", "4000 0000 0000 0002",
                YearMonth.of(2030, 4), "123");

        assertThrows(BookingException.class,
                () -> book(CUSTOMER, FlightFixture.WS200, seat, 15900, declined));

        assertEquals(0, count("SELECT count(*) FROM reservations r JOIN seats s ON s.id = r.seat_id"
                + " WHERE r.customer_id = 1 AND s.flight_id = 4 AND r.status = 'CONFIRMED'"));
        assertEquals(0, count("SELECT count(*) FROM payments"));
    }

    @Test
    void book_paymentInsertFails_rollsBackReservationAndPayment() throws SQLException {
        PaymentRepository failingPayments = new PaymentRepository() {
            @Override
            public com.flyres.domain.booking.Payment insert(long reservationId,
                                                             com.flyres.domain.booking.Payment payment) {
                paymentRepository.insert(reservationId, payment);
                throw new IllegalStateException("simulated persistence failure");
            }

            @Override
            public java.util.Optional<com.flyres.domain.booking.Payment> findByReservationId(long reservationId) {
                return paymentRepository.findByReservationId(reservationId);
            }

            @Override
            public void markRefunded(long reservationId, LocalDateTime at) {
                paymentRepository.markRefunded(reservationId, at);
            }

            @Override
            public List<com.flyres.domain.booking.PaymentRecord> findRecordsByCustomer(long customerId) {
                return paymentRepository.findRecordsByCustomer(customerId);
            }
        };
        BookingController failingBooking = new BookingController(reservations, seats,
                new SqliteFlightRepository(database), users, new PaymentController(failingPayments, FlightFixture.NOW),
                promotions, new TransactionRunner(database), FlightFixture.NOW, new Random(12));
        Seat seat = freeSeat(FlightFixture.WS200);

        assertThrows(IllegalStateException.class,
                () -> failingBooking.book(CUSTOMER,
                        new BookingRequest(1, FlightFixture.WS200, seat.id(), 15900, approvedCard())));

        assertEquals(0, count("SELECT count(*) FROM reservations r JOIN seats s ON s.id = r.seat_id"
                + " WHERE r.customer_id = 1 AND s.flight_id = 4 AND r.status = 'CONFIRMED'"));
        assertEquals(0, count("SELECT count(*) FROM payments"));
    }

    @Test
    void book_departedFlight_throwsBookingException() {
        assertThrows(BookingException.class,
                () -> book(CUSTOMER, 2, seats.findByFlight(2).get(0).seat(), 18900, approvedCard()));
    }

    @Test
    void book_archivedFlight_throwsBookingException() {
        assertThrows(BookingException.class,
                () -> book(CUSTOMER, FlightFixture.AC106_ARCHIVED,
                        seats.findByFlight(FlightFixture.AC106_ARCHIVED).get(0).seat(), 18900, approvedCard()));
    }

    @Test
    void book_seatFromOtherFlight_throwsBookingException() {
        Seat seat = freeSeat(FlightFixture.WS200);

        BookingException failure = assertThrows(BookingException.class,
                () -> book(CUSTOMER, FlightFixture.AC104, seat, 18900, approvedCard()));

        assertEquals(BookingController.SEAT_NOT_ON_FLIGHT, failure.getMessage());
    }

    @Test
    void book_priceChanged_throwsBookingExceptionWithCurrentFare() {
        Seat seat = freeSeat(FlightFixture.WS200);

        BookingException failure = assertThrows(BookingException.class,
                () -> book(CUSTOMER, FlightFixture.WS200, seat, 18901, approvedCard()));

        assertEquals("The fare changed to $159.00. Review and try again.", failure.getMessage());
    }

    @Test
    void book_secondSeatSameFlight_throwsBookingException() {
        Seat seat = seats.findByFlight(FlightFixture.AC104).stream()
                .filter(availability -> !availability.taken()).findFirst().orElseThrow().seat();

        BookingException failure = assertThrows(BookingException.class,
                () -> book(CUSTOMER, FlightFixture.AC104, seat, 18900, approvedCard()));

        assertEquals("You already have a seat on this flight.", failure.getMessage());
    }

    @Test
    void book_forAnotherCustomer_throwsAccessDeniedException() {
        Seat seat = freeSeat(FlightFixture.WS200);
        BookingRequest request = new BookingRequest(OTHER_CUSTOMER.getId(), FlightFixture.WS200,
                seat.id(), 15900, approvedCard());

        assertThrows(AccessDeniedException.class, () -> booking.book(CUSTOMER, request));
    }

    @Test
    void book_asAdmin_throwsAccessDeniedException() {
        Seat seat = freeSeat(FlightFixture.WS200);

        assertThrows(AccessDeniedException.class,
                () -> book(ADMIN, FlightFixture.WS200, seat, 15900, approvedCard()));
    }

    // ---------- My trips (FLY-09) ----------

    @Test
    void listMyReservations_customer_groupsOwnTripsByEffectiveStatus() throws SQLException {
        // Fixture: CONF01 on AC104 (18:00 today, upcoming) and CANC01 (cancelled), both for customer 1.
        FlightFixture.insertReservation(database.getConnection(), "PAST01", 1, "1A", "CONFIRMED");
        FlightFixture.insertReservation(database.getConnection(), "ARCH01", FlightFixture.AC106_ARCHIVED, "1A",
                "CANCELLED");
        book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());

        MyTrips trips = booking.listMyReservations(CUSTOMER);

        assertEquals(List.of("AC104", "WS200"), flightNumbers(trips.upcoming()));
        assertEquals(List.of("AC100"), flightNumbers(trips.past()));
        assertEquals(ReservationStatus.COMPLETED, trips.past().get(0).status());
        assertEquals(2, trips.cancelled().size());
        assertTrue(trips.cancelled().stream().anyMatch(ReservationSummary::isFlightRemoved));
    }

    @Test
    void listMyReservations_returnsOnlyTheActorsReservations() {
        assertTrue(booking.listMyReservations(OTHER_CUSTOMER).isEmpty());
    }

    @Test
    void listMyReservations_asAdmin_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> booking.listMyReservations(ADMIN));
    }

    @Test
    void getReservation_ownTrip_includesPaymentRecord() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());

        ReservationDetails details = booking.getReservation(CUSTOMER, saved.getId());

        assertEquals(saved.getConfirmationCode(), details.summary().reservation().getConfirmationCode());
        assertEquals(ReservationStatus.CONFIRMED, details.summary().status());
        assertEquals("4242", details.paymentRecord().orElseThrow().getCardLast4());
        assertEquals(PaymentStatus.COMPLETED, details.paymentRecord().orElseThrow().getStatus());
    }

    @Test
    void getReservation_otherCustomersReservation_throwsAccessDeniedException() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());

        assertThrows(AccessDeniedException.class, () -> booking.getReservation(OTHER_CUSTOMER, saved.getId()));
    }

    @Test
    void getReservation_unknownId_throwsNotFoundException() {
        NotFoundException failure = assertThrows(NotFoundException.class, () -> booking.getReservation(CUSTOMER, 999));

        assertEquals(BookingController.TRIP_NOT_FOUND, failure.getMessage());
    }

    @Test
    void getReservation_asAdmin_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> booking.getReservation(ADMIN, 1));
    }

    // ---------- Cancel (FLY-10) ----------

    @Test
    void cancelReservation_upcoming_cancelsRefundsAndFreesTheSeat() {
        Seat seat = freeSeat(FlightFixture.WS200);
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, seat, 15900, approvedCard());

        ReservationDetails cancelled = booking.cancelReservation(CUSTOMER, saved.getId());

        LocalDateTime now = LocalDateTime.now(FlightFixture.NOW);
        assertEquals(ReservationStatus.CANCELLED, cancelled.summary().status());
        assertEquals(PaymentStatus.REFUNDED, cancelled.paymentRecord().orElseThrow().getStatus());
        Reservation stored = reservations.findById(saved.getId()).orElseThrow();
        assertEquals(ReservationStatus.CANCELLED, stored.getStatus());
        assertEquals(now, stored.getCancelledAt().orElseThrow());
        var payment = paymentRepository.findByReservationId(saved.getId()).orElseThrow();
        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
        assertEquals(now, payment.getRefundedAt().orElseThrow());
        assertTrue(seats.findByFlight(FlightFixture.WS200).stream()
                .filter(availability -> availability.seat().id() == seat.id())
                .noneMatch(SeatAvailability::taken));
    }

    @Test
    void cancelReservation_alreadyCancelled_throwsBookingExceptionAndRefundsOnce() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());
        booking.cancelReservation(CUSTOMER, saved.getId());

        BookingException failure = assertThrows(BookingException.class,
                () -> booking.cancelReservation(CUSTOMER, saved.getId()));

        assertEquals(BookingController.ALREADY_CANCELLED, failure.getMessage());
        assertEquals(PaymentStatus.REFUNDED,
                paymentRepository.findByReservationId(saved.getId()).orElseThrow().getStatus());
    }

    @Test
    void cancelReservation_departedFlight_throwsBookingException() throws SQLException {
        // AC100 (flight 1) left at 08:00 on the fixture's "today".
        FlightFixture.insertReservation(database.getConnection(), "PAST01", 1, "1A", "CONFIRMED");
        long id = reservations.findByCustomer(1).stream()
                .filter(r -> r.getConfirmationCode().equals("PAST01")).findFirst().orElseThrow().getId();

        BookingException failure = assertThrows(BookingException.class, () -> booking.cancelReservation(CUSTOMER, id));

        assertEquals(BookingController.ALREADY_DEPARTED, failure.getMessage());
        assertEquals(ReservationStatus.CONFIRMED, reservations.findById(id).orElseThrow().getStatus());
    }

    @Test
    void cancelReservation_otherCustomer_throwsAccessDeniedException() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());

        assertThrows(AccessDeniedException.class, () -> booking.cancelReservation(OTHER_CUSTOMER, saved.getId()));
        assertEquals(ReservationStatus.CONFIRMED, reservations.findById(saved.getId()).orElseThrow().getStatus());
    }

    @Test
    void cancelReservation_unknownId_throwsNotFoundException() {
        assertThrows(NotFoundException.class, () -> booking.cancelReservation(CUSTOMER, 999));
    }

    @Test
    void cancelReservation_asAdmin_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> booking.cancelReservation(ADMIN, 1));
    }

    @Test
    void cancelReservation_refundsStoredAmountNotCurrentPrice() throws SQLException {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());
        try (var statement = database.getConnection()
                .prepareStatement("UPDATE flights SET price_cents = 99900 WHERE id = ?")) {
            statement.setLong(1, FlightFixture.WS200);
            statement.executeUpdate();
        }

        ReservationDetails cancelled = booking.cancelReservation(CUSTOMER, saved.getId());

        assertEquals(15900, cancelled.paymentRecord().orElseThrow().getAmountCents());
        assertEquals(15900, paymentRepository.findByReservationId(saved.getId()).orElseThrow().getAmountCents());
    }

    @Test
    void cancelReservation_refundFails_rollsBackTheCancellation() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());
        PaymentRepository failingRefunds = new PaymentRepository() {
            @Override
            public com.flyres.domain.booking.Payment insert(long reservationId,
                                                             com.flyres.domain.booking.Payment payment) {
                return paymentRepository.insert(reservationId, payment);
            }

            @Override
            public java.util.Optional<com.flyres.domain.booking.Payment> findByReservationId(long reservationId) {
                return paymentRepository.findByReservationId(reservationId);
            }

            @Override
            public void markRefunded(long reservationId, LocalDateTime at) {
                throw new IllegalStateException("simulated refund failure");
            }

            @Override
            public List<com.flyres.domain.booking.PaymentRecord> findRecordsByCustomer(long customerId) {
                return paymentRepository.findRecordsByCustomer(customerId);
            }
        };
        BookingController failing = new BookingController(reservations, seats, new SqliteFlightRepository(database),
                users, new PaymentController(failingRefunds, FlightFixture.NOW), promotions,
                new TransactionRunner(database), FlightFixture.NOW, new Random(12));

        assertThrows(IllegalStateException.class, () -> failing.cancelReservation(CUSTOMER, saved.getId()));

        assertEquals(ReservationStatus.CONFIRMED, reservations.findById(saved.getId()).orElseThrow().getStatus());
        assertEquals(PaymentStatus.COMPLETED,
                paymentRepository.findByReservationId(saved.getId()).orElseThrow().getStatus());
    }

    // ---------- Change seat (FLY-11) ----------

    private Seat freeSeatOtherThan(long flightId, Seat taken) {
        return seats.findByFlight(flightId).stream()
                .filter(availability -> !availability.taken() && availability.seat().id() != taken.id())
                .map(SeatAvailability::seat)
                .findFirst().orElseThrow();
    }

    @Test
    void changeSeat_freeSeatSameFlight_movesSeatAndKeepsAmountCodeAndPayment() {
        Seat original = freeSeat(FlightFixture.WS200);
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, original, 15900, approvedCard());
        Seat target = freeSeatOtherThan(FlightFixture.WS200, original);

        ReservationDetails changed = booking.changeSeat(CUSTOMER, saved.getId(), target.id());

        assertEquals(target.label(), changed.summary().reservation().getSeat().label());
        Reservation stored = reservations.findById(saved.getId()).orElseThrow();
        assertEquals(target.id(), stored.getSeat().id());
        assertEquals(saved.getConfirmationCode(), stored.getConfirmationCode());
        assertEquals(15900, stored.getAmountCents());
        var payment = paymentRepository.findByReservationId(saved.getId()).orElseThrow();
        assertEquals(PaymentStatus.COMPLETED, payment.getStatus());
        assertEquals(15900, payment.getAmountCents());
        var availability = seats.findByFlight(FlightFixture.WS200);
        assertTrue(availability.stream().filter(s -> s.seat().id() == original.id()).noneMatch(SeatAvailability::taken));
        assertTrue(availability.stream().filter(s -> s.seat().id() == target.id()).allMatch(SeatAvailability::taken));
    }

    @Test
    void changeSeat_seatTaken_throwsBookingExceptionAndKeepsOldSeat() throws SQLException {
        // The fixture only has customer 1; OTHER_CUSTOMER (id 2) needs a row before they can book.
        try (var insert = database.getConnection().prepareStatement("""
                INSERT INTO users (id, role, email, password_hash, password_salt, first_name, last_name, created_at)
                VALUES (?, 'CUSTOMER', 'other@example.com', 'hash', 'salt', 'Other', 'Customer', '2030-01-01T00:00:00')""")) {
            insert.setLong(1, OTHER_CUSTOMER.getId());
            insert.executeUpdate();
        }
        Seat mine = freeSeat(FlightFixture.WS200);
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, mine, 15900, approvedCard());
        Seat theirs = freeSeatOtherThan(FlightFixture.WS200, mine);
        book(OTHER_CUSTOMER, FlightFixture.WS200, theirs, 15900, approvedCard());

        BookingException failure = assertThrows(BookingException.class,
                () -> booking.changeSeat(CUSTOMER, saved.getId(), theirs.id()));

        assertEquals("Seat " + theirs.label() + " was just taken. Pick another seat.", failure.getMessage());
        assertEquals(mine.id(), reservations.findById(saved.getId()).orElseThrow().getSeat().id());
    }

    @Test
    void changeSeat_sameSeat_throwsBookingException() {
        Seat mine = freeSeat(FlightFixture.WS200);
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, mine, 15900, approvedCard());

        BookingException failure = assertThrows(BookingException.class,
                () -> booking.changeSeat(CUSTOMER, saved.getId(), mine.id()));

        assertEquals(BookingController.SAME_SEAT, failure.getMessage());
    }

    @Test
    void changeSeat_seatOnAnotherFlight_throwsBookingException() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());
        Seat otherFlight = freeSeat(FlightFixture.AC104);

        BookingException failure = assertThrows(BookingException.class,
                () -> booking.changeSeat(CUSTOMER, saved.getId(), otherFlight.id()));

        assertEquals(BookingController.SEAT_NOT_ON_FLIGHT, failure.getMessage());
    }

    @Test
    void changeSeat_departedFlight_throwsBookingException() throws SQLException {
        FlightFixture.insertReservation(database.getConnection(), "PAST01", 1, "1A", "CONFIRMED");
        long id = reservations.findByCustomer(1).stream()
                .filter(r -> r.getConfirmationCode().equals("PAST01")).findFirst().orElseThrow().getId();
        Seat other = seats.findByFlight(1).stream().map(SeatAvailability::seat)
                .filter(s -> s.label().equals("2A")).findFirst().orElseThrow();

        BookingException failure = assertThrows(BookingException.class,
                () -> booking.changeSeat(CUSTOMER, id, other.id()));

        assertEquals(BookingController.SEAT_CHANGE_DEPARTED, failure.getMessage());
    }

    @Test
    void changeSeat_cancelledTrip_throwsBookingException() {
        Seat mine = freeSeat(FlightFixture.WS200);
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, mine, 15900, approvedCard());
        booking.cancelReservation(CUSTOMER, saved.getId());

        BookingException failure = assertThrows(BookingException.class,
                () -> booking.changeSeat(CUSTOMER, saved.getId(), freeSeatOtherThan(FlightFixture.WS200, mine).id()));

        assertEquals(BookingController.SEAT_CHANGE_CANCELLED, failure.getMessage());
    }

    @Test
    void changeSeat_otherCustomer_throwsAccessDeniedException() {
        Seat mine = freeSeat(FlightFixture.WS200);
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, mine, 15900, approvedCard());

        assertThrows(AccessDeniedException.class,
                () -> booking.changeSeat(OTHER_CUSTOMER, saved.getId(), freeSeatOtherThan(FlightFixture.WS200, mine).id()));
    }

    @Test
    void changeSeat_unknownReservationOrSeat_throwsNotFoundException() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());

        assertThrows(NotFoundException.class, () -> booking.changeSeat(CUSTOMER, 999, 1));
        assertThrows(NotFoundException.class, () -> booking.changeSeat(CUSTOMER, saved.getId(), 99_999));
    }

    @Test
    void changeSeat_asAdmin_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> booking.changeSeat(ADMIN, 1, 1));
    }

    private static List<String> flightNumbers(List<ReservationSummary> trips) {
        return trips.stream().map(t -> t.reservation().getFlight().getFlightNumber()).toList();
    }

    @Test
    void confirmationCodeGenerator_retriesCollisionAndUsesAllowedCharacters() {
        AtomicInteger checks = new AtomicInteger();
        ReservationRepository codeRepository = new ReservationRepository() {
            @Override
            public Reservation insert(Reservation reservation) {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.util.Optional<Reservation> findById(long id) {
                return java.util.Optional.empty();
            }

            @Override
            public java.util.List<Reservation> findByCustomer(long customerId) {
                return java.util.List.of();
            }

            @Override
            public void markCancelled(long reservationId, LocalDateTime at) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void updateSeat(long reservationId, Seat newSeat) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean existsByCode(String confirmationCode) {
                return checks.getAndIncrement() == 0;
            }

            @Override
            public boolean hasConfirmedOnFlight(long customerId, long flightId) {
                return false;
            }

            @Override
            public java.util.List<com.flyres.domain.booking.PassengerEntry> findPassengers(long flightId) {
                return java.util.List.of();
            }

            @Override
            public java.util.List<Reservation> findConfirmedByFlight(long flightId) {
                return java.util.List.of();
            }
        };
        ConfirmationCodeGenerator generator = new ConfirmationCodeGenerator(new Random(5));

        String code = generator.next(codeRepository);

        assertEquals(2, checks.get());
        assertTrue(code.matches("[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{6}"));
    }

    @Test
    void confirmationCodeGenerator_sameSeed_returnsDeterministicCode() {
        String first = new ConfirmationCodeGenerator(new Random(42)).next(emptyCodeRepository());
        String second = new ConfirmationCodeGenerator(new Random(42)).next(emptyCodeRepository());

        assertEquals(first, second);
    }

    private static ReservationRepository emptyCodeRepository() {
        return new ReservationRepository() {
            @Override
            public Reservation insert(Reservation reservation) {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.util.Optional<Reservation> findById(long id) {
                return java.util.Optional.empty();
            }

            @Override
            public java.util.List<Reservation> findByCustomer(long customerId) {
                return java.util.List.of();
            }

            @Override
            public void markCancelled(long reservationId, LocalDateTime at) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void updateSeat(long reservationId, Seat newSeat) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean existsByCode(String confirmationCode) {
                return false;
            }

            @Override
            public boolean hasConfirmedOnFlight(long customerId, long flightId) {
                return false;
            }

            @Override
            public java.util.List<com.flyres.domain.booking.PassengerEntry> findPassengers(long flightId) {
                return java.util.List.of();
            }

            @Override
            public java.util.List<Reservation> findConfirmedByFlight(long flightId) {
                return java.util.List.of();
            }
        };
    }

    // ---------- Monthly offers at payment (FLY-22, ADR-0024) ----------

    @Test
    void book_withDeliveredOffer_chargesAndStoresTheDiscountedFare() throws SQLException {
        deliverOffer(1, 15, "YVR", "YYC", CUSTOMER.getId());
        Seat seat = freeSeat(FlightFixture.WS200);

        BookingConfirmation confirmation = booking.book(CUSTOMER, new BookingRequest(CUSTOMER.getId(),
                FlightFixture.WS200, seat.id(), 13515, approvedCard(), 1L));

        Reservation stored = reservations.findById(confirmation.reservation().getId()).orElseThrow();
        assertEquals(13515, stored.getAmountCents());
        assertEquals(13515, paymentRepository.findByReservationId(stored.getId()).orElseThrow().getAmountCents());
    }

    @Test
    void book_offerNotDeliveredToCustomer_throwsBookingExceptionAndSavesNothing() throws SQLException {
        deliverOffer(1, 15, "YYC", "YVR", SECOND_CUSTOMER_ID);
        Seat seat = freeSeat(FlightFixture.WS200);

        BookingException refused = assertThrows(BookingException.class, () -> booking.book(CUSTOMER,
                new BookingRequest(CUSTOMER.getId(), FlightFixture.WS200, seat.id(), 13515, approvedCard(), 1L)));

        assertEquals(PromotionController.OFFER_UNAVAILABLE, refused.getMessage());
        assertEquals(0, count("SELECT count(*) FROM reservations WHERE seat_id = " + seat.id()));
    }

    @Test
    void book_offerForAnotherRoute_throwsBookingException() throws SQLException {
        deliverOffer(1, 15, "YYC", "YVR", CUSTOMER.getId());
        Seat seat = freeSeat(FlightFixture.WS300);

        assertThrows(BookingException.class, () -> booking.book(CUSTOMER, new BookingRequest(CUSTOMER.getId(),
                FlightFixture.WS300, seat.id(), 27965, approvedCard(), 1L)));
    }

    @Test
    void book_offerWithFullFareShown_throwsBookingExceptionWithDiscountedFare() throws SQLException {
        deliverOffer(1, 15, "YYC", "YVR", CUSTOMER.getId());
        Seat seat = freeSeat(FlightFixture.WS200);

        BookingException changed = assertThrows(BookingException.class, () -> booking.book(CUSTOMER,
                new BookingRequest(CUSTOMER.getId(), FlightFixture.WS200, seat.id(), 15900, approvedCard(), 1L)));

        assertEquals("The fare changed to $135.15. Review and try again.", changed.getMessage());
    }

    @Test
    void book_asAgentWithCustomersOffer_chargesTheDiscountedFare() throws SQLException {
        deliverOffer(1, 15, "YYC", "YVR", SECOND_CUSTOMER_ID);
        Seat seat = freeSeat(FlightFixture.WS200);

        BookingConfirmation confirmation = booking.book(AGENT, new BookingRequest(SECOND_CUSTOMER_ID,
                FlightFixture.WS200, seat.id(), 13515, approvedCard(), 1L));

        assertEquals(13515, confirmation.reservation().getAmountCents());
    }

    /** Adds promotion {@code id} for the fixture month (March 2030) if needed and delivers it to {@code customerId}. */
    private void deliverOffer(long id, int percent, String origin, String destination, long customerId)
            throws SQLException {
        try (var statement = database.getConnection().prepareStatement("""
                INSERT OR IGNORE INTO promotions (id, title, description, target_month, status, created_at,
                                                  discount_percent, origin_code, destination_code)
                VALUES (?, 'Offer', 'Details', '2030-03', 'SCHEDULED', '2030-03-01T00:00:00', ?, ?, ?)""")) {
            statement.setLong(1, id);
            statement.setInt(2, percent);
            statement.setString(3, origin);
            statement.setString(4, destination);
            statement.executeUpdate();
        }
        try (var statement = database.getConnection().prepareStatement("""
                INSERT INTO promotion_deliveries (promotion_id, customer_id, delivery_month, delivered_at)
                VALUES (?, ?, '2030-03', '2030-03-01T09:00:00')""")) {
            statement.setLong(1, id);
            statement.setLong(2, customerId);
            statement.executeUpdate();
        }
    }

    // ---------- Acting on behalf of a customer (FLY-15) ----------

    @Test
    void book_asAgentForCustomer_createsReservationForThatCustomer() {
        Seat seat = freeSeat(FlightFixture.WS200);

        BookingConfirmation confirmation = booking.book(AGENT, new BookingRequest(SECOND_CUSTOMER_ID,
                FlightFixture.WS200, seat.id(), 15900, approvedCard()));

        Reservation stored = reservations.findById(confirmation.reservation().getId()).orElseThrow();
        assertEquals(SECOND_CUSTOMER_ID, stored.getCustomerId());
        assertEquals(ReservationStatus.CONFIRMED, stored.getStatus());
        assertEquals(15900, stored.getAmountCents());
        assertEquals(PaymentStatus.COMPLETED,
                paymentRepository.findByReservationId(stored.getId()).orElseThrow().getStatus());
        assertTrue(reservations.findByCustomer(AGENT.getId()).isEmpty());
    }

    @Test
    void book_asAgentForStaffId_throwsNotFoundException() throws SQLException {
        Seat seat = freeSeat(FlightFixture.WS200);

        NotFoundException staff = assertThrows(NotFoundException.class, () -> booking.book(AGENT,
                new BookingRequest(AGENT.getId(), FlightFixture.WS200, seat.id(), 15900, approvedCard())));
        NotFoundException unknown = assertThrows(NotFoundException.class, () -> booking.book(AGENT,
                new BookingRequest(999, FlightFixture.WS200, seat.id(), 15900, approvedCard())));

        assertEquals(CustomerManagementController.CUSTOMER_NOT_FOUND, staff.getMessage());
        assertEquals(CustomerManagementController.CUSTOMER_NOT_FOUND, unknown.getMessage());
        assertEquals(0, count("SELECT count(*) FROM payments"));
    }

    @Test
    void book_asAgentForCustomerAlreadyOnFlight_throwsBookingException() {
        Seat seat = freeSeat(FlightFixture.AC104);

        BookingException failure = assertThrows(BookingException.class, () -> booking.book(AGENT,
                new BookingRequest(CUSTOMER.getId(), FlightFixture.AC104, seat.id(), 18900, approvedCard())));

        assertEquals("This customer already has a seat on this flight.", failure.getMessage());
    }

    @Test
    void book_asCustomerForSecondCustomer_throwsAccessDeniedException() {
        Seat seat = freeSeat(FlightFixture.WS200);

        assertThrows(AccessDeniedException.class, () -> booking.book(CUSTOMER,
                new BookingRequest(SECOND_CUSTOMER_ID, FlightFixture.WS200, seat.id(), 15900, approvedCard())));
    }

    @Test
    void getReservation_asAgent_returnsAnyCustomersTripWithPayment() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());

        ReservationDetails details = booking.getReservation(AGENT, saved.getId());

        assertEquals(saved.getConfirmationCode(), details.summary().reservation().getConfirmationCode());
        assertTrue(details.paymentRecord().isPresent());
    }

    @Test
    void cancelReservation_asAgent_cancelsAndRefunds() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());

        ReservationDetails cancelled = booking.cancelReservation(AGENT, saved.getId());

        assertEquals(ReservationStatus.CANCELLED, cancelled.summary().status());
        assertEquals(PaymentStatus.REFUNDED,
                paymentRepository.findByReservationId(saved.getId()).orElseThrow().getStatus());
        assertEquals(15900, paymentRepository.findByReservationId(saved.getId()).orElseThrow().getAmountCents());
    }

    @Test
    void cancelReservation_asAgentAlreadyCancelled_throwsBookingException() {
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());
        booking.cancelReservation(CUSTOMER, saved.getId());

        BookingException failure = assertThrows(BookingException.class,
                () -> booking.cancelReservation(AGENT, saved.getId()));

        assertEquals(BookingController.ALREADY_CANCELLED, failure.getMessage());
    }

    @Test
    void changeSeat_asAgent_updatesSeat() {
        Seat original = freeSeat(FlightFixture.WS200);
        Reservation saved = book(CUSTOMER, FlightFixture.WS200, original, 15900, approvedCard());
        Seat target = freeSeatOtherThan(FlightFixture.WS200, original);

        ReservationDetails moved = booking.changeSeat(AGENT, saved.getId(), target.id());

        assertEquals(target.label(), moved.summary().reservation().getSeat().label());
        assertEquals(target.id(), reservations.findById(saved.getId()).orElseThrow().getSeat().id());
        assertEquals(15900, moved.summary().reservation().getAmountCents());
    }

    @Test
    void listReservationsForCustomer_asAgent_returnsCustomersReservations() {
        book(CUSTOMER, FlightFixture.WS200, freeSeat(FlightFixture.WS200), 15900, approvedCard());
        booking.book(AGENT, new BookingRequest(SECOND_CUSTOMER_ID, FlightFixture.WS300,
                freeSeat(FlightFixture.WS300).id(), 32900, approvedCard()));

        List<ReservationSummary> first = booking.listReservationsForCustomer(AGENT, CUSTOMER.getId());
        List<ReservationSummary> second = booking.listReservationsForCustomer(AGENT, SECOND_CUSTOMER_ID);

        assertEquals(List.of("WS200", "AC104", "AC104"), flightNumbers(first));
        assertEquals(List.of("WS300"), flightNumbers(second));
    }

    @Test
    void listReservationsForCustomer_asCustomerOwnId_returnsOwnReservations() {
        List<ReservationSummary> own = booking.listReservationsForCustomer(CUSTOMER, CUSTOMER.getId());

        assertEquals(List.of("CONF01", "CANC01").stream().sorted().toList(), own.stream()
                .map(trip -> trip.reservation().getConfirmationCode()).sorted().toList());
    }

    @Test
    void listReservationsForCustomer_asOtherCustomer_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class,
                () -> booking.listReservationsForCustomer(OTHER_CUSTOMER, CUSTOMER.getId()));
    }

    @Test
    void listReservationsForCustomer_asAgentForStaffId_throwsNotFoundException() {
        assertThrows(NotFoundException.class, () -> booking.listReservationsForCustomer(AGENT, AGENT.getId()));
    }

    @Test
    void listReservationsForCustomer_asAdmin_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class,
                () -> booking.listReservationsForCustomer(ADMIN, CUSTOMER.getId()));
    }

    private Seat freeSeat(long flightId) {
        return seats.findByFlight(flightId).stream()
                .filter(availability -> !availability.taken())
                .map(SeatAvailability::seat)
                .findFirst().orElseThrow();
    }

    private Reservation book(User actor, long flightId, Seat seat, long expectedPrice, PaymentDetails payment) {
        return bookWithPayment(actor, flightId, seat, expectedPrice, payment).reservation();
    }

    private BookingConfirmation bookWithPayment(User actor, long flightId, Seat seat, long expectedPrice,
                                                PaymentDetails payment) {
        return booking.book(actor, new BookingRequest(actor.getId(), flightId, seat.id(), expectedPrice, payment));
    }

    private static PaymentDetails approvedCard() {
        return new PaymentDetails("Maya Patel", "4242 4242 4242 4242", YearMonth.of(2030, 4), "123");
    }

    private int count(String sql) throws SQLException {
        try (var statement = database.getConnection().createStatement();
             var rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getInt(1);
        }
    }
}