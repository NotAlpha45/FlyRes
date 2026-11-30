package com.flyres.control;

import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.common.security.PasswordHasher;
import com.flyres.common.validation.Validators;
import com.flyres.domain.booking.ReservationSummary;
import com.flyres.domain.user.Customer;
import com.flyres.domain.user.CustomerProfile;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.repository.NewUser;
import com.flyres.repository.PaymentRepository;
import com.flyres.repository.ReservationRepository;
import com.flyres.repository.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * &lt;&lt;control&gt;&gt; Customer management for flight agents: find customers, open a customer's profile
 * with their trips and payment records, create customer profiles with a temporary password, and edit a
 * customer's details. Every method is for {@code AGENT}s only, and only customer
 * accounts can be reached: staff accounts look as if they don't exist.
 */
public final class CustomerManagementController {

    /** Shown for an unknown id and for a staff id alike, so the screen never reveals staff accounts. */
    public static final String CUSTOMER_NOT_FOUND = "That customer could not be found.";

    /** Field names of the New customer form; the same as on the registration form. */
    public static final String FIRST_NAME = AuthenticationController.FIRST_NAME;
    public static final String LAST_NAME = AuthenticationController.LAST_NAME;
    public static final String EMAIL = AuthenticationController.EMAIL;
    public static final String PHONE = AuthenticationController.PHONE;

    static final int TEMPORARY_PASSWORD_LENGTH = 12;
    /** Letters and digits that can't be misread when read aloud or copied by hand: no 0/O, 1/l/I. */
    static final String TEMPORARY_PASSWORD_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    static final String TEMPORARY_PASSWORD_DIGITS = "23456789";

    /** Newest departure first, so upcoming and recent trips lead the profile. */
    private static final Comparator<ReservationSummary> NEWEST_DEPARTURE_FIRST = Comparator
            .comparing((ReservationSummary trip) -> trip.reservation().getFlight().getDepartureTime())
            .reversed();

    private final UserRepository users;
    private final ReservationRepository reservations;
    private final PaymentRepository payments;
    private final PasswordHasher hasher;
    private final Clock clock;
    private final Random random;

    public CustomerManagementController(UserRepository users, ReservationRepository reservations,
                                        PaymentRepository payments, PasswordHasher hasher, Clock clock,
                                        Random random) {
        this.users = Objects.requireNonNull(users);
        this.reservations = Objects.requireNonNull(reservations);
        this.payments = Objects.requireNonNull(payments);
        this.hasher = Objects.requireNonNull(hasher);
        this.clock = Objects.requireNonNull(clock);
        this.random = Objects.requireNonNull(random);
    }

    /** Customers matching {@code query} by name, email or phone, sorted by name; a blank query lists all. */
    public List<Customer> searchCustomers(User actor, String query) {
        Access.require(actor, "manage customers", Role.AGENT);
        return users.searchCustomers(query == null ? "" : query.strip());
    }

    /** One customer's details, trips (newest departure first) and payment records (newest first). */
    public CustomerProfile getCustomerProfile(User actor, long customerId) {
        Access.require(actor, "manage customers", Role.AGENT);
        Customer customer = requireCustomer(customerId);
        List<ReservationSummary> trips = reservations.findByCustomer(customerId).stream()
                .map(reservation -> reservation.summaryAt(clock))
                .sorted(NEWEST_DEPARTURE_FIRST)
                .toList();
        return new CustomerProfile(customer, trips, payments.findRecordsByCustomer(customerId));
    }

    /** Creates a customer profile with a fresh temporary password, which is returned once and stored only as a hash. */
    public CreatedCustomer createCustomer(User actor, NewCustomerRequest request) {
        Access.require(actor, "manage customers", Role.AGENT);
        Objects.requireNonNull(request, "request");
        CustomerFields.check(request.firstName(), request.lastName(), request.email(), request.phone())
                .throwIfAny();

        String email = Validators.normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            throw new ValidationException(EMAIL, CustomerFields.DUPLICATE_EMAIL);
        }

        String temporaryPassword = temporaryPassword(random);
        NewUser customer = new NewUser(
                Role.CUSTOMER,
                email,
                request.firstName().strip(),
                request.lastName().strip(),
                Validators.trimToNull(request.phone()),
                hasher.hash(temporaryPassword),
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
        return new CreatedCustomer((Customer) users.insert(customer), temporaryPassword);
    }

    /**
     * Replaces a customer's name, email and phone and returns the updated customer. The password, role,
     * reservations and payments are untouched; a blank phone clears it.
     */
    public Customer updateCustomer(User actor, long customerId, CustomerUpdate update) {
        Access.require(actor, "manage customers", Role.AGENT);
        Objects.requireNonNull(update, "update");
        requireCustomer(customerId);
        return applyUpdate(customerId, update);
    }

    /**
     * A customer edits their own name, email and phone (My account), with the same rules as an agent's edit.
     * Returns the updated customer, e.g. to refresh the name shown in the top bar.
     */
    public Customer updateOwnProfile(User actor, CustomerUpdate update) {
        Access.require(actor, "edit your profile", Role.CUSTOMER);
        Objects.requireNonNull(update, "update");
        return applyUpdate(actor.getId(), update);
    }

    /** Validates {@code update} for customer {@code customerId}, stores it and returns the customer as stored. */
    private Customer applyUpdate(long customerId, CustomerUpdate update) {
        CustomerFields.check(update.firstName(), update.lastName(), update.email(), update.phone())
                .throwIfAny();

        String email = Validators.normalizeEmail(update.email());
        if (users.existsByEmailExcluding(email, customerId)) {
            throw new ValidationException(EMAIL, CustomerFields.DUPLICATE_EMAIL);
        }

        users.updateProfile(customerId, update.firstName().strip(), update.lastName().strip(), email,
                Validators.trimToNull(update.phone()));
        return requireCustomer(customerId);
    }

    /** The customer with this id; an unknown id and a staff id both throw {@link #CUSTOMER_NOT_FOUND}. */
    private Customer requireCustomer(long customerId) {
        User user = users.findById(customerId).orElseThrow(() -> new NotFoundException(CUSTOMER_NOT_FOUND));
        if (!(user instanceof Customer customer)) {
            throw new NotFoundException(CUSTOMER_NOT_FOUND);
        }
        return customer;
    }

    /**
     * A {@value #TEMPORARY_PASSWORD_LENGTH}-character password from the unambiguous alphabet. One random position
     * holds a letter and another a digit, so it always meets the password policy.
     */
    static String temporaryPassword(Random random) {
        String alphabet = TEMPORARY_PASSWORD_LETTERS + TEMPORARY_PASSWORD_DIGITS;
        int letterAt = random.nextInt(TEMPORARY_PASSWORD_LENGTH);
        int digitAt = (letterAt + 1 + random.nextInt(TEMPORARY_PASSWORD_LENGTH - 1)) % TEMPORARY_PASSWORD_LENGTH;
        StringBuilder password = new StringBuilder(TEMPORARY_PASSWORD_LENGTH);
        for (int i = 0; i < TEMPORARY_PASSWORD_LENGTH; i++) {
            String from = i == letterAt ? TEMPORARY_PASSWORD_LETTERS
                    : i == digitAt ? TEMPORARY_PASSWORD_DIGITS
                    : alphabet;
            password.append(from.charAt(random.nextInt(from.length())));
        }
        return password.toString();
    }
}
