package com.flyres.control;

/**
 * What an agent types on the New customer form, unvalidated. {@code phone} is optional.
 * {@link CustomerManagementController#createCustomer} checks every field.
 */
public record NewCustomerRequest(String firstName, String lastName, String email, String phone) {
}
