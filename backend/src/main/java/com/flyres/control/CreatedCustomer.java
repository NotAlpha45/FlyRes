package com.flyres.control;

import com.flyres.domain.user.Customer;
import java.util.Objects;

/**
 * A customer an agent just created, with the temporary password to hand over. The password exists only
 * here: the database holds its hash, and {@link #toString()} leaves it out so it can never reach a log.
 */
public record CreatedCustomer(Customer customer, String temporaryPassword) {

    public CreatedCustomer {
        Objects.requireNonNull(customer, "customer");
        Objects.requireNonNull(temporaryPassword, "temporaryPassword");
    }

    @Override
    public String toString() {
        return "CreatedCustomer[customer=" + customer.getEmail() + "]";
    }
}
