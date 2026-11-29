package com.flyres.control;

import com.flyres.common.exception.NotFoundException;
import com.flyres.domain.booking.ReservationSummary;
import com.flyres.domain.user.Customer;
import com.flyres.domain.user.CustomerProfile;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.repository.PaymentRepository;
import com.flyres.repository.ReservationRepository;
import com.flyres.repository.UserRepository;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * &lt;&lt;control&gt;&gt; Customer management for flight agents: find customers and open a customer's profile
 * with their trips and payment records. Every method is for {@code AGENT}s only, and only customer
 * accounts can be reached: staff accounts look as if they don't exist.
 */
public final class CustomerManagementController {

    /** Shown for an unknown id and for a staff id alike, so the screen never reveals staff accounts. */
    public static final String CUSTOMER_NOT_FOUND = "That customer could not be found.";

    /** Newest departure first, so upcoming and recent trips lead the profile. */
    private static final Comparator<ReservationSummary> NEWEST_DEPARTURE_FIRST = Comparator
            .comparing((ReservationSummary trip) -> trip.reservation().getFlight().getDepartureTime())
            .reversed();

    private final UserRepository users;
    private final ReservationRepository reservations;
    private final PaymentRepository payments;
    private final Clock clock;

    public CustomerManagementController(UserRepository users, ReservationRepository reservations,
                                        PaymentRepository payments, Clock clock) {
        this.users = Objects.requireNonNull(users);
        this.reservations = Objects.requireNonNull(reservations);
        this.payments = Objects.requireNonNull(payments);
        this.clock = Objects.requireNonNull(clock);
    }

    /** Customers matching {@code query} by name, email or phone, sorted by name; a blank query lists all. */
    public List<Customer> searchCustomers(User actor, String query) {
        Access.require(actor, "manage customers", Role.AGENT);
        return users.searchCustomers(query == null ? "" : query.strip());
    }

    /** One customer's details, trips (newest departure first) and payment records (newest first). */
    public CustomerProfile getCustomerProfile(User actor, long customerId) {
        Access.require(actor, "manage customers", Role.AGENT);
        User user = users.findById(customerId).orElseThrow(() -> new NotFoundException(CUSTOMER_NOT_FOUND));
        if (!(user instanceof Customer customer)) {
            throw new NotFoundException(CUSTOMER_NOT_FOUND);
        }
        List<ReservationSummary> trips = reservations.findByCustomer(customerId).stream()
                .map(reservation -> reservation.summaryAt(clock))
                .sorted(NEWEST_DEPARTURE_FIRST)
                .toList();
        return new CustomerProfile(customer, trips, payments.findRecordsByCustomer(customerId));
    }
}
