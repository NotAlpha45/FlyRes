package com.flyres.ui;

import com.flyres.domain.user.Customer;
import com.flyres.domain.user.User;
import java.util.Objects;
import java.util.Optional;

/**
 * Who is logged in right now and, for an agent, which customer they are booking for. One per application;
 * cleared on logout.
 */
public final class AppSession {

    private User currentUser;
    /** The customer an agent is booking for, while the booking flow is open; UI state only. */
    private Customer bookingFor;

    /** Starts a session for {@code user}. */
    public void login(User user) {
        this.currentUser = Objects.requireNonNull(user);
        this.bookingFor = null;
    }

    /**
     * Replaces the logged-in user with a fresh copy of the same account, e.g. after they edit their own profile,
     * so the session doesn't keep a stale name or email.
     */
    public void refreshUser(User updated) {
        Objects.requireNonNull(updated);
        if (currentUser == null || currentUser.getId() != updated.getId()) {
            throw new IllegalArgumentException("Only the logged-in user's own account can be refreshed");
        }
        this.currentUser = updated;
    }

    /** Ends the session. */
    public void logout() {
        this.currentUser = null;
        this.bookingFor = null;
    }

    /**
     * Starts an agent's "on behalf of" booking flow for {@code customer}. Purely a UI convenience: the
     * booking control checks again that the actor may book for this customer.
     */
    public void startBookingFor(Customer customer) {
        this.bookingFor = Objects.requireNonNull(customer);
    }

    /** Ends the "on behalf of" booking flow, if one is open; the next search is a normal one. */
    public void stopBookingFor() {
        this.bookingFor = null;
    }

    /** The customer an agent is booking for, if an "on behalf of" booking flow is open. */
    public Optional<Customer> bookingFor() {
        return Optional.ofNullable(bookingFor);
    }

    public boolean isLoggedIn() {
        return currentUser != null;
    }

    public Optional<User> currentUser() {
        return Optional.ofNullable(currentUser);
    }

    /** The logged-in user, to pass as the acting user to a control; fails if nobody is logged in. */
    public User requireUser() {
        if (currentUser == null) {
            throw new IllegalStateException("No user is logged in");
        }
        return currentUser;
    }
}
