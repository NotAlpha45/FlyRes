package com.flyres.control;

import com.flyres.common.validation.ValidationErrors;
import com.flyres.common.validation.Validators;

/**
 * The checks on a customer's own fields (names, email, optional phone), shared by self-registration and
 * agent-created profiles so the two can never drift apart. Errors use the field names
 * {@link AuthenticationController#FIRST_NAME}, {@code LAST_NAME}, {@code EMAIL} and {@code PHONE}.
 * The wording is neutral, so it reads right to a customer and to an agent typing for one.
 */
final class CustomerFields {

    static final String DUPLICATE_EMAIL = "An account with this email already exists.";

    private CustomerFields() {
    }

    /** Checks every field and returns the errors found, so the caller can add its own before throwing. */
    static ValidationErrors check(String firstName, String lastName, String email, String phone) {
        ValidationErrors errors = new ValidationErrors();
        checkName(errors, AuthenticationController.FIRST_NAME, firstName, "first name");
        checkName(errors, AuthenticationController.LAST_NAME, lastName, "last name");

        if (Validators.isBlank(email)) {
            errors.add(AuthenticationController.EMAIL, "Enter an email.");
        } else if (!Validators.isEmail(email)) {
            errors.add(AuthenticationController.EMAIL, "Enter a valid email, like name@example.com.");
        }

        if (!Validators.isBlank(phone) && !Validators.isPhone(phone)) {
            errors.add(AuthenticationController.PHONE, "Enter a valid phone number, like 403-555-0142.");
        }
        return errors;
    }

    private static void checkName(ValidationErrors errors, String field, String value, String label) {
        if (Validators.isBlank(value)) {
            errors.add(field, "Enter a " + label + ".");
        } else if (value.strip().length() > Validators.NAME_MAX_LENGTH) {
            errors.add(field, "Use at most " + Validators.NAME_MAX_LENGTH + " characters.");
        }
    }
}
