package com.flyres.control;

/**
 * The new details an agent typed for an existing customer, unvalidated. A blank {@code phone} clears it.
 * {@link CustomerManagementController#updateCustomer} checks every field.
 */
public record CustomerUpdate(String firstName, String lastName, String email, String phone) {
}
