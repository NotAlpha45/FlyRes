# ADR-0012: Agent — create a customer profile with a temporary password

- **Status:** Accepted
- **Date:** 2026-11-29
- **Issue:** FLY-13 (#15)
- **Control(s):** `CustomerManagementController` (extended), `AuthenticationController` (refactored)

## Context

Spec §3.3 lets a flight agent "create customer profiles", for example for someone booking by phone. `CLAUDE.md` adds that such a profile gets a **temporary password shown once**. Customers can already self-register (FLY-04, ADR-0002), so two screens now create the same kind of account.

Rules that constrain the design:

- Passwords are PBKDF2-hashed with a per-user salt. A plain password is never stored or logged.
- Role checks live in the control (rule 7). The view makes one control call per action (rule 6).
- "Now" and randomness are injected (`Clock`, `Random`) so tests stay deterministic.
- The UI may not import `common.validation` (`ArchitectureTest`), so it cannot share validation code with the backend.

## Feature overview

- On **Customers**, an agent clicks **New customer** and gets a form for first name, last name, email and optional phone.
- **Create customer** shows errors inline under each field:
  - missing names;
  - a malformed email;
  - a bad phone;
  - an email that already exists. `Maya@Example.com` collides with `maya@example.com`.
- On success, a dialog says *"Account created for Sam Rivera"* and shows the 12-character temporary password in a read-only field, with a **Copy** button that writes to the system clipboard.
- **Done** closes the dialog and opens the new customer's profile, with a success toast that does not include the password.
- The customer can log in with the email and the temporary password straight away.
- **Cancel** or **← Back to Customers** discards the form.
- Customers and admins never see the button, and the control refuses them anyway.

## Design

| Layer | Class | Responsibility |
| --- | --- | --- |
| `<<boundary>>` | `CustomerFormViewController` (new), `CustomerListViewController` (New customer button) | Read the form, call `createCustomer` once, show inline errors, show the password dialog, open the profile. |
| `<<control>>` | `CustomerManagementController.createCustomer` | `AGENT`-only check, field validation, duplicate-email check, password generation, hashing, insert. |
| `<<control>>` helper | `CustomerFields` (package-private, new) | The name, email and phone checks shared with `AuthenticationController.registerCustomer`. |
| Records | `NewCustomerRequest`, `CreatedCustomer` (`control`) | The form input, and the result carrying the one-time password. |
| Repository | `UserRepository.existsByEmail`, `insert` (reused) | No new data access. |

Main flow: `CustomerFormViewController.onSave` → `createCustomer(agent, request)`. The control then does the following:

1. `Access.require(AGENT)`.
2. `CustomerFields.check(...).throwIfAny()`.
3. `existsByEmail` checks for a duplicate.
4. `temporaryPassword(random)` generates the password.
5. `hasher.hash(...)` hashes it.
6. `users.insert(NewUser(CUSTOMER, …, createdAt = now(clock)))` saves the customer.

It returns `CreatedCustomer`, and the view shows the dialog, then goes to `CUSTOMER_PROFILE`.

## Decisions

### D1. Where the shared customer-field rules live

- **Options:**
  - A. Copy the checks into `createCustomer`.
  - B. Put a helper in `common.validation`.
  - C. Use a package-private `CustomerFields` helper in `control` that returns `ValidationErrors`.
- **Decision:** C.
- **Why:** these rules say which fields a *customer* needs and what the messages are. That is use-case policy, not a generic check like `Validators.isEmail`, so it belongs in the control layer.
  - Keeping the helper package-private leaves it off the public API.
  - Returning `ValidationErrors` instead of throwing lets registration add its password errors, so the user still sees every error at once.
  - A would let the two forms drift apart, which the issue explicitly wants to prevent.
- **Field names:** they are unchanged (`firstName`, `lastName`, `email`, `phone`). `CustomerManagementController` re-exports them as constants, so its form does not import `AuthenticationController`.

### D2. Neutral error wording

- **Options:**
  - A. Keep the registration wording ("Enter your email."), so an agent would read "your".
  - B. Pass the wording in per caller.
  - C. Use neutral wording for both ("Enter an email.", "Enter a first name.").
- **Decision:** C.
- **Why:** the wording reads correctly for a customer and for an agent typing on a customer's behalf, and it keeps one message per rule.
  - B would bring back two message sets, which is the drift D1 removes.
  - No test or screen depended on the old "your" wording.

### D3. Generating the temporary password

- **Options:**
  - A. A random string with retries until it has a letter and a digit.
  - B. Fixed positions for the letter and the digit.
  - C. 12 characters from an unambiguous alphabet, with one random position forced to a letter and another forced to a digit.
- **Decision:** C.
- **The alphabet:** 56 characters, leaving out `0 O 1 l I`.
- **Why:** the result always passes `Validators.isStrongPassword` with exactly 12 draws.
  - A has no fixed bound on the number of draws, which makes tests depend on the seed.
  - B makes the password predictable at known positions.
  - The ambiguous characters are left out because an agent may read the password aloud over the phone.
  - 12 characters from 56 gives about 69 bits, which is plenty for a short-lived credential behind PBKDF2.
- **Testing:** `Random` is injected (`SecureRandom` in `FlyResBackend`), so a 5,000-seed property test checks the policy deterministically.

### D4. Showing the password exactly once

- **Options:**
  - A. Store the plain password so the agent can look it up again.
  - B. Show it in a toast.
  - C. Return it once in `CreatedCustomer`, show it in a modal dialog with Copy, and keep no copy.
- **Decision:** C.
- **Why:** only the hash reaches the database, and the plain value lives only in the returned record and the dialog.
  - `CreatedCustomer.toString()` leaves the password out, so a stray log line or exception message can't leak it. A test checks this.
  - A toast disappears after 3 seconds and can't be copied.
  - If the agent loses the password, they can't recover it. The fix is a password reset, which is out of scope (see Consequences).

### D5. Who may create customers

- **Options:**
  - A. `AGENT` and `ADMIN`.
  - B. `AGENT` only.
- **Decision:** B.
- **Why:** `CLAUDE.md` gives this to agents, and every `CustomerManagementController` method is `AGENT`-only (ADR-0011). Admins manage flights and promotions, not customer accounts.

### D6. The duplicate-email check

- **Options:**
  - A. Rely on the `UNIQUE COLLATE NOCASE` constraint and translate the SQL error.
  - B. Check with `existsByEmail` first, as registration does.
- **Decision:** B.
- **Why:** it produces the same inline message as registration, and SQLite errors stay inside `data.sqlite`.
  - The unique constraint is still the final guard.
  - A race between the check and the insert can't happen in a single-user desktop app.

### D7. No forced password change

- **Options:**
  - A. Add a `must_change_password` flag and a change-password screen on first login.
  - B. Let the temporary password work like any other password.
- **Decision:** B, for now.
- **Why:** password change in general is a separate enhancement issue, and the issue lists forcing a change as out of scope.
  - The schema is untouched.
  - When the enhancement lands, a `must_change_password` column and a check in `AuthenticationController.login` can be added without changing this flow.

## Consequences

- **FLY-14** can reuse `CustomerFormView` in edit mode. The title, hint and button labels already have ids, and `CustomerFields` is ready for `updateCustomer`.
- Registration and agent creation can no longer disagree on field rules.
- **Limitations:**
  - A temporary password that is lost can't be recovered.
  - The customer isn't forced to change it.
  - Both wait for the password enhancement.

## Verification

- **`CustomerManagementControllerTest`:**
  - `createCustomer_validRequest_createsCustomerWithWorkingTemporaryPassword` logs in through `AuthenticationController`.
  - `_storesOnlyASaltedHash`, `_untrimmedInput_isTrimmedAndEmailLowerCased`, `_appearsInSearchWithCreationTime`.
  - `_duplicateEmailDifferentCase_…`, `_invalidEmail_…`, `_blankFieldsAndBadPhone_reportsEveryFieldAndSavesNothing`.
  - `_asCustomer_…`, `_asAdmin_throwsAccessDeniedException`.
  - `createdCustomer_toString_omitsTemporaryPassword`.
  - `temporaryPassword_manySeeds_alwaysMeetsPolicy`, `_alphabet_hasNoLookAlikeCharacters`, `_sameSeed_isDeterministic`.
- **`AuthenticationControllerTest`:** still green after the refactor.
- **By hand:** `rm -rf ~/.flyres && ./gradlew run`.
  1. Log in as `agent@flyres.ca`.
  2. Go to Customers → New customer and create Sam Rivera / `sam@example.com`.
  3. Copy the password, then log out.
  4. Log in as `sam@example.com` with it, and you land as a customer.
  5. As the agent again, try `Maya@Example.com` and expect an inline error on Email.
