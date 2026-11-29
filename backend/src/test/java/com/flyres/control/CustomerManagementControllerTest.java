package com.flyres.control;

import static com.flyres.control.CustomerManagementController.CUSTOMER_NOT_FOUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.security.PasswordHash;
import com.flyres.data.DatabaseManager;
import com.flyres.data.sqlite.SqliteFlightRepository;
import com.flyres.data.sqlite.SqlitePaymentRepository;
import com.flyres.data.sqlite.SqliteReservationRepository;
import com.flyres.data.sqlite.SqliteUserRepository;
import com.flyres.domain.booking.PaymentRecord;
import com.flyres.domain.booking.PaymentStatus;
import com.flyres.domain.booking.ReservationStatus;
import com.flyres.domain.booking.ReservationSummary;
import com.flyres.domain.user.Customer;
import com.flyres.domain.user.CustomerProfile;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.repository.NewUser;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Runs against the seeded demo data (ids: 1 admin, 2 agent, 3 Maya, 4 Omar). Seeded dates are relative to
 * today, so the clock is fixed at the moment the test starts.
 */
class CustomerManagementControllerTest {

    private static final long ADMIN_ID = 1;
    private static final long AGENT_ID = 2;
    private static final long MAYA_ID = 3;
    private static final long OMAR_ID = 4;

    private DatabaseManager database;
    private SqliteUserRepository users;
    private CustomerManagementController customers;
    private User agent;

    @BeforeEach
    void setUp() {
        database = DatabaseManager.forTestingWithSeedData();
        users = new SqliteUserRepository(database);
        Clock now = Clock.fixed(Clock.systemDefaultZone().instant(), Clock.systemDefaultZone().getZone());
        customers = new CustomerManagementController(users,
                new SqliteReservationRepository(database, new SqliteFlightRepository(database)),
                new SqlitePaymentRepository(database), now);
        agent = user(AGENT_ID);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    // ---------- searchCustomers ----------

    @Test
    void searchCustomers_byPartialName_returnsMatchesSorted() {
        List<Customer> found = customers.searchCustomers(agent, "a");

        assertEquals(List.of("Omar Haddad", "Maya Patel"), found.stream().map(User::getFullName).toList());
    }

    @Test
    void searchCustomers_queryWithSurroundingSpaces_isTrimmed() {
        List<Customer> found = customers.searchCustomers(agent, "  pat  ");

        assertEquals(List.of(MAYA_ID), found.stream().map(User::getId).toList());
    }

    @Test
    void searchCustomers_blankOrNullQuery_listsEveryCustomerButNoStaff() {
        assertEquals(List.of(OMAR_ID, MAYA_ID), customers.searchCustomers(agent, "").stream().map(User::getId).toList());
        assertEquals(2, customers.searchCustomers(agent, null).size());
    }

    @Test
    void searchCustomers_asCustomer_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> customers.searchCustomers(user(MAYA_ID), "pat"));
    }

    @Test
    void searchCustomers_asAdmin_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> customers.searchCustomers(user(ADMIN_ID), "pat"));
    }

    @Test
    void searchCustomers_noActor_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> customers.searchCustomers(null, "pat"));
    }

    // ---------- getCustomerProfile ----------

    @Test
    void getCustomerProfile_customer_returnsReservationsAndPayments() {
        CustomerProfile maya = customers.getCustomerProfile(agent, MAYA_ID);

        assertEquals("maya@example.com", maya.customer().getEmail());
        assertEquals(2, maya.reservations().size());
        assertTrue(maya.reservations().stream().allMatch(trip -> trip.status() == ReservationStatus.CONFIRMED));
        assertEquals(List.of("MK9F4T", "MK7Q2D"),
                maya.payments().stream().map(PaymentRecord::confirmationCode).toList());
        assertTrue(maya.payments().stream().allMatch(payment -> payment.status() == PaymentStatus.COMPLETED));
        assertTrue(maya.payments().stream().allMatch(payment -> payment.cardLast4().equals("4242")));
    }

    @Test
    void getCustomerProfile_cancelledTrip_showsCancelledAndRefunded() {
        CustomerProfile omar = customers.getCustomerProfile(agent, OMAR_ID);

        ReservationSummary cancelled = omar.reservations().stream()
                .filter(trip -> trip.reservation().getConfirmationCode().equals("OM5R1X"))
                .findFirst().orElseThrow();
        assertEquals(ReservationStatus.CANCELLED, cancelled.status());
        PaymentRecord refund = omar.payments().stream()
                .filter(payment -> payment.confirmationCode().equals("OM5R1X"))
                .findFirst().orElseThrow();
        assertEquals(PaymentStatus.REFUNDED, refund.status());
        assertTrue(refund.refundedAt().isAfter(refund.paidAt()));
        assertEquals(21900, refund.amountCents());
    }

    @Test
    void getCustomerProfile_trips_newestDepartureFirst() {
        List<LocalDateTime> departures = customers.getCustomerProfile(agent, MAYA_ID).reservations().stream()
                .map(trip -> trip.reservation().getFlight().getDepartureTime())
                .toList();

        assertEquals(departures.stream().sorted(java.util.Comparator.reverseOrder()).toList(), departures);
    }

    @Test
    void getCustomerProfile_customerWithoutTrips_hasEmptyLists() {
        User fresh = users.insert(new NewUser(Role.CUSTOMER, "new@example.com", "New", "Customer", null,
                new PasswordHash("hash", "salt"), LocalDateTime.of(2026, 1, 1, 9, 0)));

        CustomerProfile profile = customers.getCustomerProfile(agent, fresh.getId());

        assertTrue(profile.reservations().isEmpty());
        assertTrue(profile.payments().isEmpty());
    }

    @Test
    void getCustomerProfile_staffId_throwsNotFoundException() {
        NotFoundException admin = assertThrows(NotFoundException.class,
                () -> customers.getCustomerProfile(agent, ADMIN_ID));
        NotFoundException self = assertThrows(NotFoundException.class,
                () -> customers.getCustomerProfile(agent, AGENT_ID));

        assertEquals(CUSTOMER_NOT_FOUND, admin.getMessage());
        assertEquals(CUSTOMER_NOT_FOUND, self.getMessage());
    }

    @Test
    void getCustomerProfile_unknownId_throwsNotFoundException() {
        NotFoundException e = assertThrows(NotFoundException.class, () -> customers.getCustomerProfile(agent, 999));

        assertEquals(CUSTOMER_NOT_FOUND, e.getMessage());
    }

    @Test
    void getCustomerProfile_asCustomer_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> customers.getCustomerProfile(user(MAYA_ID), MAYA_ID));
    }

    private User user(long id) {
        return users.findById(id).orElseThrow();
    }
}
