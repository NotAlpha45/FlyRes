# ADR-0013: Agent — edit customer details

- **Status:** Accepted
- **Date:** 2026-11-29
- **Issue:** FLY-14 (#16)
- **Control(s):** `CustomerManagementController` (extended)

## Context

Spec §3.3 lets a flight agent "view and edit customer details". FLY-12 (ADR-0011) gave agents the customer profile. FLY-13 (ADR-0012) added the customer form and the shared `CustomerFields` rules. This issue lets an agent change a customer's first name, last name, email and phone.

The issue offered to record this as a section of ADR-0011. Accepted ADRs are superseded, never rewritten, so it gets its own record.

Rules that constrain the design:

- Role checks live in the control (rule 7), and staff accounts are unreachable through customer management (ADR-0011).
- The field rules must stay the same as registration and agent creation (ADR-0012, D1).
- The password and role are never editable here.
- A reservation keeps the amount paid, and a payment keeps the cardholder name typed at payment time.

## Feature overview

- On a customer's profile, **Edit** opens the customer form in edit mode:
  - the title reads "Edit Omar Haddad", and the top bar reads "Edit customer";
  - the fields are prefilled;
  - the button reads **Save changes**;
  - the back link reads "← Back to profile".
- **Save changes** checks the same rules as registration and shows errors inline. Three cases need a note:
  - An email used by *another* account is refused on the Email field.
  - Changing only the letter case of the customer's own email is accepted, and the email is stored lower-case.
  - A blank phone clears it.
- On success, a toast says "Customer details saved." and the profile reopens with the new values. Back from the profile still restores the Customers search.
- **Cancel** or **← Back to profile** discards the changes.
- Saving without changing anything succeeds.
- The new email is the login from then on, the old one stops working, and the password is unchanged. Trips and payment records are untouched.

## Design

| Layer | Class | Responsibility |
| --- | --- | --- |
| `<<boundary>>` | `CustomerFormViewController` (edit mode: `editCustomer`), `CustomerProfileViewController` (Edit button) | Prefill, call `updateCustomer` once, show inline errors or the toast, return to the profile. |
| `<<control>>` | `CustomerManagementController.updateCustomer` | `AGENT`-only check, customer-only target, `CustomerFields` rules, email uniqueness excluding self, update, re-read. |
| Record | `CustomerUpdate` (`control`) | The new details as typed. |
| Repository | `UserRepository.existsByEmailExcluding`, `updateProfile` (new) | Data access contracts. |
| Data | `SqliteUserRepository` | `SELECT 1 … WHERE email = ? AND id <> ?`; `UPDATE users SET first_name, last_name, email, phone WHERE id = ?`. |

The main flow, `updateCustomer(agent, id, update)`:

1. `Access.require(AGENT)`.
2. `requireCustomer(id)`, which throws `NotFoundException` for an unknown or staff id.
3. `CustomerFields.check(...).throwIfAny()`.
4. `existsByEmailExcluding(normalised email, id)`.
5. `updateProfile(...)`.
6. Re-read and return the `Customer`.

## Decisions

### D1. Check the target before the fields

- **Options:**
  - A. Validate the fields first, then look up the target.
  - B. Look up the target first.
- **Decision:** B.
- **Why:** an agent editing a missing or staff account learns nothing about field rules, and every id that isn't a customer fails the same way (ADR-0011, D2). Field validation only makes sense for a customer that exists.
- **Shared lookup:** `getCustomerProfile` and `updateCustomer` now use one private `requireCustomer` helper, so the staff-hiding rule lives in one place.

### D2. Email uniqueness "excluding self"

- **Options:**
  - A. Reuse `existsByEmail` and skip the check when the email equals the current one.
  - B. Add a repository query `existsByEmailExcluding(email, userId)`.
- **Decision:** B.
- **Why:** the comparison happens in SQL against the `COLLATE NOCASE` column, so `MAYA@EXAMPLE.COM` for Maya passes and `maya@example.com` for Omar fails. No case-folding logic is duplicated in Java.
- **Backstop:** the `UNIQUE` constraint still guards the column. Like ADR-0012 D6, there's no race in a single-user desktop app.

### D3. Return a re-read customer

- **Options:**
  - A. Build the updated `Customer` in the control from the input.
  - B. Re-read it with `findById` after the update.
- **Decision:** B.
- **Why:** entities are immutable and created by `UserFactory`, so a re-read returns exactly what is stored, including normalisation. The extra query is negligible on local SQLite.

### D4. A single statement, no transaction

- **Options:**
  - A. Wrap the update in `TransactionRunner`.
  - B. Run one `UPDATE`.
- **Decision:** B.
- **Why:** `TransactionRunner` is for multi-step writes. This is one row in one statement, which SQLite applies atomically.

### D5. One form, two routes

- **Options:**
  - A. A separate `CustomerEditView`.
  - B. One `CustomerFormView` with a mode set by `editCustomer`, and a second `ViewId` (`CUSTOMER_EDIT`) pointing at the same FXML.
- **Decision:** B.
- **Why:** the fields, labels and inline errors are identical, so one FXML keeps them in sync, as FLY-13 intended.
  - The router takes its top-bar title from the `ViewId`, so a second id gives "Edit customer" without special-casing the router.
  - Create mode stays the default.

### D6. Payment names are not synced

- **Options:**
  - A. Rewrite past payment cardholder names to the new profile name.
  - B. Leave them.
- **Decision:** B.
- **Why:** the cardholder name is what was typed on the card at payment time, a historical record, and may legitimately differ from the profile name. This also matches the rule that later changes never affect existing reservations.

## Consequences

- Agents can now keep contact details current, and FLY-15 can rely on an up-to-date profile when booking on a customer's behalf.
- Customers still can't edit their own profile or change their password. That is the enhancement issue, which could reuse `CustomerFields` and `updateProfile`.
- If an agent changes a customer's email, the customer must be told, because there is no notification.

## Verification

- **`CustomerManagementControllerTest`:**
  - `updateCustomer_validChange_persists`, `_noChanges_succeeds`.
  - `_newEmail_isTheLoginFromNowOnWithTheSamePassword`, `_keepsTripsAndPayments`.
  - `_emailTakenByOther_throwsValidationException`, `_ownEmailDifferentCase_succeeds`.
  - `_invalidFields_throwsValidationExceptionAndChangesNothing`, `_blankPhone_clearsPhone`.
  - `_staffAccount_throwsNotFoundException`, `_unknownId_throwsNotFoundException`, `_asCustomer_throwsAccessDeniedException`.
- **`SqliteUserRepositoryTest`:**
  - `existsByEmailExcluding_onlyOwnEmail_returnsFalse`, `_emailOfAnotherUserInAnyCase_returnsTrue`.
  - `updateProfile_existingUser_replacesDetailsAndKeepsPasswordRoleAndCreation`, `_emailOfAnotherUser_throwsDataAccessException`.
- **By hand:** `rm -rf ~/.flyres && ./gradlew run`, then log in as `agent@flyres.ca` and go to Customers → Omar → **Edit**.
  1. Change the phone and the last name, then save. The profile shows the new values.
  2. Set the email to `maya@example.com`. You get an inline error.
  3. Open Maya, set her email to `MAYA@EXAMPLE.COM`, and save. It is stored lower-case.
  4. Log in as Omar with `Customer#2026`, using his new email if you changed it.
