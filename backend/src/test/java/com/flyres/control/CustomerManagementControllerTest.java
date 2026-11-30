package com.flyres.control;

import static com.flyres.control.CustomerManagementController.CUSTOMER_NOT_FOUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.common.security.PasswordHash;
import com.flyres.common.security.PasswordHasher;
import com.flyres.common.validation.Validators;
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
import com.flyres.repository.UserCredentials;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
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
    private final PasswordHasher hasher = new PasswordHasher();
    private Clock now;
    private CustomerManagementController customers;
    private User agent;

    @BeforeEach
    void setUp() {
        database = DatabaseManager.forTestingWithSeedData();
        users = new SqliteUserRepository(database);
        now = Clock.fixed(Clock.systemDefaultZone().instant(), Clock.systemDefaultZone().getZone());
        customers = new CustomerManagementController(users,
                new SqliteReservationRepository(database, new SqliteFlightRepository(database)),
                new SqlitePaymentRepository(database), hasher, now, new Random(42));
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

    // ---------- createCustomer ----------

    private static NewCustomerRequest sam() {
        return new NewCustomerRequest("Sam", "Rivera", "sam@example.com", "403-555-0199");
    }

    @Test
    void createCustomer_validRequest_createsCustomerWithWorkingTemporaryPassword() {
        CreatedCustomer created = customers.createCustomer(agent, sam());

        assertEquals(Role.CUSTOMER, created.customer().getRole());
        assertEquals("Sam Rivera", created.customer().getFullName());
        assertEquals(12, created.temporaryPassword().length());
        AuthenticationController authentication = new AuthenticationController(users, hasher, now);
        User loggedIn = authentication.login("sam@example.com", created.temporaryPassword());
        assertEquals(created.customer().getId(), loggedIn.getId());
        assertEquals(Role.CUSTOMER, loggedIn.getRole());
    }

    @Test
    void createCustomer_validRequest_storesOnlyASaltedHash() {
        CreatedCustomer created = customers.createCustomer(agent, sam());

        PasswordHash stored = users.findCredentialsByEmail("sam@example.com").map(UserCredentials::password)
                .orElseThrow();
        assertNotEquals(created.temporaryPassword(), stored.hash());
        assertFalse(stored.hash().contains(created.temporaryPassword()));
        assertFalse(stored.salt().isBlank());
        assertTrue(hasher.verify(created.temporaryPassword(), stored));
    }

    @Test
    void createCustomer_untrimmedInput_isTrimmedAndEmailLowerCased() {
        Customer created = customers.createCustomer(agent,
                new NewCustomerRequest("  Sam ", " Rivera  ", "  Sam@Example.COM ", "   ")).customer();

        assertEquals("Sam", created.getFirstName());
        assertEquals("Rivera", created.getLastName());
        assertEquals("sam@example.com", created.getEmail());
        assertTrue(created.getPhone().isEmpty());
    }

    @Test
    void createCustomer_validRequest_appearsInSearchWithCreationTime() {
        CreatedCustomer created = customers.createCustomer(agent, sam());

        List<Customer> found = customers.searchCustomers(agent, "rivera");
        assertEquals(List.of(created.customer().getId()), found.stream().map(User::getId).toList());
        assertEquals(LocalDateTime.now(now).withNano(0), found.get(0).getCreatedAt());
    }

    @Test
    void createCustomer_duplicateEmailDifferentCase_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> customers.createCustomer(agent,
                new NewCustomerRequest("Maya", "Patel", "Maya@Example.com", null)));

        assertEquals(Set.of(CustomerManagementController.EMAIL), e.getFieldErrors().keySet());
        assertEquals("An account with this email already exists.",
                e.getFieldErrors().get(CustomerManagementController.EMAIL));
    }

    @Test
    void createCustomer_invalidEmail_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> customers.createCustomer(agent,
                new NewCustomerRequest("Sam", "Rivera", "sam.example.com", null)));

        assertEquals(Set.of(CustomerManagementController.EMAIL), e.getFieldErrors().keySet());
    }

    @Test
    void createCustomer_blankFieldsAndBadPhone_reportsEveryFieldAndSavesNothing() {
        int before = customers.searchCustomers(agent, "").size();

        ValidationException e = assertThrows(ValidationException.class, () -> customers.createCustomer(agent,
                new NewCustomerRequest(" ", null, "", "abc")));

        assertEquals(Set.of(CustomerManagementController.FIRST_NAME, CustomerManagementController.LAST_NAME,
                        CustomerManagementController.EMAIL, CustomerManagementController.PHONE),
                e.getFieldErrors().keySet());
        assertEquals(before, customers.searchCustomers(agent, "").size());
    }

    @Test
    void createCustomer_asCustomer_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> customers.createCustomer(user(MAYA_ID), sam()));
        assertTrue(users.findCredentialsByEmail("sam@example.com").isEmpty());
    }

    @Test
    void createCustomer_asAdmin_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> customers.createCustomer(user(ADMIN_ID), sam()));
    }

    @Test
    void createdCustomer_toString_omitsTemporaryPassword() {
        CreatedCustomer created = customers.createCustomer(agent, sam());

        assertFalse(created.toString().contains(created.temporaryPassword()));
    }

    // ---------- updateCustomer ----------

    @Test
    void updateCustomer_validChange_persists() {
        Customer updated = customers.updateCustomer(agent, OMAR_ID,
                new CustomerUpdate(" Omar ", " Haddad-Khan ", "omar@example.com", " 587-555-0123 "));

        assertEquals("Omar Haddad-Khan", updated.getFullName());
        assertEquals("587-555-0123", updated.getPhone().orElseThrow());
        Customer reloaded = customers.getCustomerProfile(agent, OMAR_ID).customer();
        assertEquals(updated.getFullName(), reloaded.getFullName());
        assertEquals(updated.getPhone(), reloaded.getPhone());
    }

    @Test
    void updateCustomer_noChanges_succeeds() {
        Customer omar = (Customer) user(OMAR_ID);

        Customer updated = customers.updateCustomer(agent, OMAR_ID, new CustomerUpdate(omar.getFirstName(),
                omar.getLastName(), omar.getEmail(), omar.getPhone().orElse(null)));

        assertEquals(omar.getFullName(), updated.getFullName());
        assertEquals(omar.getEmail(), updated.getEmail());
        assertEquals(omar.getPhone(), updated.getPhone());
    }

    @Test
    void updateCustomer_newEmail_isTheLoginFromNowOnWithTheSamePassword() {
        customers.updateCustomer(agent, OMAR_ID,
                new CustomerUpdate("Omar", "Haddad", "Omar.Haddad@Example.com", null));

        AuthenticationController authentication = new AuthenticationController(users, hasher, now);
        assertEquals(OMAR_ID, authentication.login("omar.haddad@example.com", "Customer#2026").getId());
        assertThrows(ValidationException.class, () -> authentication.login("omar@example.com", "Customer#2026"));
    }

    @Test
    void updateCustomer_keepsTripsAndPayments() {
        CustomerProfile before = customers.getCustomerProfile(agent, OMAR_ID);

        customers.updateCustomer(agent, OMAR_ID, new CustomerUpdate("Omar", "Renamed", "omar@example.com", null));

        CustomerProfile after = customers.getCustomerProfile(agent, OMAR_ID);
        assertEquals(before.reservations().size(), after.reservations().size());
        assertEquals(before.payments(), after.payments());
    }

    @Test
    void updateCustomer_emailTakenByOther_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> customers.updateCustomer(agent,
                OMAR_ID, new CustomerUpdate("Omar", "Haddad", "maya@example.com", null)));

        assertEquals(Map.of(CustomerManagementController.EMAIL, "An account with this email already exists."),
                e.getFieldErrors());
        assertEquals("omar@example.com", user(OMAR_ID).getEmail());
    }

    @Test
    void updateCustomer_ownEmailDifferentCase_succeeds() {
        Customer updated = customers.updateCustomer(agent, MAYA_ID,
                new CustomerUpdate("Maya", "Patel", "MAYA@EXAMPLE.COM", null));

        assertEquals("maya@example.com", updated.getEmail());
    }

    @Test
    void updateCustomer_invalidFields_throwsValidationExceptionAndChangesNothing() {
        ValidationException e = assertThrows(ValidationException.class, () -> customers.updateCustomer(agent,
                OMAR_ID, new CustomerUpdate("", "Haddad", "not-an-email", "abc")));

        assertEquals(Set.of(CustomerManagementController.FIRST_NAME, CustomerManagementController.EMAIL,
                CustomerManagementController.PHONE), e.getFieldErrors().keySet());
        assertEquals("Omar", user(OMAR_ID).getFirstName());
    }

    @Test
    void updateCustomer_blankPhone_clearsPhone() {
        Customer updated = customers.updateCustomer(agent, MAYA_ID,
                new CustomerUpdate("Maya", "Patel", "maya@example.com", "   "));

        assertTrue(updated.getPhone().isEmpty());
        assertTrue(user(MAYA_ID).getPhone().isEmpty());
    }

    @Test
    void updateCustomer_staffAccount_throwsNotFoundException() {
        CustomerUpdate update = new CustomerUpdate("Ann", "Agent", "agent@flyres.ca", null);

        NotFoundException e = assertThrows(NotFoundException.class,
                () -> customers.updateCustomer(agent, AGENT_ID, update));

        assertEquals(CUSTOMER_NOT_FOUND, e.getMessage());
        assertEquals("agent@flyres.ca", user(AGENT_ID).getEmail());
    }

    @Test
    void updateCustomer_unknownId_throwsNotFoundException() {
        assertThrows(NotFoundException.class, () -> customers.updateCustomer(agent, 999,
                new CustomerUpdate("No", "One", "no.one@example.com", null)));
    }

    @Test
    void updateCustomer_asCustomer_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> customers.updateCustomer(user(OMAR_ID), OMAR_ID,
                new CustomerUpdate("Omar", "Hacked", "omar@example.com", null)));
        assertEquals("Haddad", user(OMAR_ID).getLastName());
    }

    // ---------- updateOwnProfile (FLY-26) ----------

    @Test
    void updateOwnProfile_customer_updates() {
        Customer updated = customers.updateOwnProfile(user(MAYA_ID),
                new CustomerUpdate(" Maya ", "Patel-Singh", "Maya.Patel@Example.com", "403-555-0177"));

        assertEquals("Maya Patel-Singh", updated.getFullName());
        assertEquals("maya.patel@example.com", updated.getEmail());
        // The agent sees the new details in Maya's profile.
        Customer seenByAgent = customers.getCustomerProfile(agent, MAYA_ID).customer();
        assertEquals("403-555-0177", seenByAgent.getPhone().orElseThrow());
        assertEquals("Maya Patel-Singh", seenByAgent.getFullName());
    }

    @Test
    void updateOwnProfile_emailTakenByOther_throwsValidationException() {
        ValidationException e = assertThrows(ValidationException.class, () -> customers.updateOwnProfile(
                user(MAYA_ID), new CustomerUpdate("Maya", "Patel", "omar@example.com", null)));

        assertEquals(Set.of(CustomerManagementController.EMAIL), e.getFieldErrors().keySet());
        assertEquals("maya@example.com", user(MAYA_ID).getEmail());
    }

    @Test
    void updateOwnProfile_blankPhone_clearsPhone() {
        Customer updated = customers.updateOwnProfile(user(MAYA_ID),
                new CustomerUpdate("Maya", "Patel", "maya@example.com", " "));

        assertTrue(updated.getPhone().isEmpty());
    }

    @Test
    void updateOwnProfile_asAgent_throwsAccessDeniedException() {
        assertThrows(AccessDeniedException.class, () -> customers.updateOwnProfile(agent,
                new CustomerUpdate("Jordan", "Lee", "agent@flyres.ca", null)));
        assertThrows(AccessDeniedException.class, () -> customers.updateOwnProfile(user(ADMIN_ID),
                new CustomerUpdate("Alex", "Morgan", "admin@flyres.ca", null)));
        assertEquals("Jordan Lee", agent.getFullName());
    }

    @Test
    void createdCustomer_canReplaceTheTemporaryPassword() {
        CreatedCustomer created = customers.createCustomer(agent, sam());
        AuthenticationController authentication = new AuthenticationController(users, hasher, now);
        User sam = authentication.login("sam@example.com", created.temporaryPassword());

        authentication.changePassword(sam, created.temporaryPassword(), "MyOwn#2027", "MyOwn#2027");

        assertEquals(sam.getId(), authentication.login("sam@example.com", "MyOwn#2027").getId());
        assertThrows(ValidationException.class,
                () -> authentication.login("sam@example.com", created.temporaryPassword()));
    }

    // ---------- temporaryPassword ----------

    @Test
    void temporaryPassword_manySeeds_alwaysMeetsPolicy() {
        String alphabet = CustomerManagementController.TEMPORARY_PASSWORD_LETTERS
                + CustomerManagementController.TEMPORARY_PASSWORD_DIGITS;
        for (long seed = 0; seed < 5_000; seed++) {
            String password = CustomerManagementController.temporaryPassword(new Random(seed));

            assertEquals(12, password.length(), "seed " + seed);
            assertTrue(Validators.isStrongPassword(password), "seed " + seed + ": " + password);
            assertTrue(password.chars().allMatch(c -> alphabet.indexOf(c) >= 0), "seed " + seed + ": " + password);
        }
    }

    @Test
    void temporaryPassword_alphabet_hasNoLookAlikeCharacters() {
        String alphabet = CustomerManagementController.TEMPORARY_PASSWORD_LETTERS
                + CustomerManagementController.TEMPORARY_PASSWORD_DIGITS;

        for (char lookAlike : "0O1lI".toCharArray()) {
            assertEquals(-1, alphabet.indexOf(lookAlike), "contains " + lookAlike);
        }
    }

    @Test
    void temporaryPassword_sameSeed_isDeterministic() {
        assertEquals(CustomerManagementController.temporaryPassword(new Random(7)),
                CustomerManagementController.temporaryPassword(new Random(7)));
    }

    private User user(long id) {
        return users.findById(id).orElseThrow();
    }
}
