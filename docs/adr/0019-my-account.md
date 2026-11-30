# ADR-0019: My account — change password and edit own profile

- **Status:** Accepted
- **Date:** 2026-11-29
- **Issue:** FLY-26 (#28)
- **Control(s):** `AuthenticationController` (password), `CustomerManagementController` (own profile)

## Context

Until now, users had no self-service:
- A password couldn't be changed after registration.
- A customer created by an agent (FLY-13, ADR-0012) kept the temporary password forever. ADR-0012 D7 left this to "the password enhancement", which is this issue.
- Customers couldn't correct their own contact details. Only an agent could (FLY-14, ADR-0013).

Rules that constrain the design:

- Passwords are PBKDF2-hashed with a per-user salt, and a plain password is never stored or logged.
- Role checks live in the control (rule 7). A view makes one control call per action (rule 6).
- The customer field rules must stay identical to registration and agent edits (`CustomerFields`, ADR-0012 D1).
- The fixed control classes stay as they are: no new control.

## Feature overview

- **My account** is a new sidebar entry for every role.
- **Profile card:**
  - **Customers** edit their first and last name, email and phone, with errors under each field:
    - an email already used by another account;
    - an invalid email or phone;
    - blank names.

    A blank phone clears it. **Save profile** shows a toast, and the top bar shows the new name at once.
  - **Agents and administrators** see their name, email, phone and role read-only, because staff details are managed by FlyRes.
- **Change password card, for every role:** current, new and confirm fields, with every error shown at once under its field:
  - "Your current password is incorrect.";
  - a new password that breaks the policy (8–128 characters, a letter and a digit);
  - a new password equal to the current one;
  - a confirmation that doesn't match.

  On success, a toast says "Password changed. Use the new one next time you log in." and the three fields are cleared. The old password stops working, and logging in with it shows the usual "Email or password is incorrect.".

## Design

| Layer | Class | Responsibility |
| --- | --- | --- |
| `<<boundary>>` | `AccountViewController` (`ui.view.account`) | Profile card: editable for customers, read-only for staff. Change-password card. One control call per action, inline errors, toasts. |
| UI state | `AppSession.refreshUser(User)`, `SceneRouter.refreshUser()` | Replace the session's user with the updated copy and redraw the top-bar name. |
| `<<control>>` | `AuthenticationController.changePassword` | Any role; verifies the current password; policy, different-from-current and confirmation checks; a new hash and salt. |
| `<<control>>` | `CustomerManagementController.updateOwnProfile` | `CUSTOMER` only; the actor's own record; same checks as the agent's `updateCustomer` through a shared private `applyUpdate`. |
| Repository | `UserRepository.updatePassword(userId, PasswordHash)` (new); `updateProfile`, `existsByEmailExcluding` (reused) | |

## Decisions

### D1. Where each operation lives

- **Options:**
  - A. A new `AccountController`.
  - B. Both operations in `AuthenticationController`.
  - C. The password in `AuthenticationController`, the profile in `CustomerManagementController`.
- **Decision:** C.
- **Why:** this is the split the issue names, and neither part needs a new control. Passwords and credentials already belong to authentication. A customer's details already belong to customer management, whose validation and duplicate-email rule this reuses.
  - A would add a control class, which `CLAUDE.md` forbids without asking.
  - B would duplicate the customer-field logic.

### D2. Share the agent's update path

- **Options:**
  - A. Copy `updateCustomer`'s body into `updateOwnProfile`.
  - B. Extract a private `applyUpdate(customerId, update)` that both call after their own role check.
- **Decision:** B.
- **Why:** the two methods differ only in who may call them and whose record is touched. Self-service and agent edits can't drift apart, and each public method keeps its own `Access.require`:
  - `AGENT` for `updateCustomer`, for any customer;
  - `CUSTOMER` for `updateOwnProfile`, for the actor's own id only.

### D3. Staff can't edit their profile here

- **Options:**
  - A. Let everyone edit their own profile.
  - B. Customers only; staff see theirs read-only.
- **Decision:** B.
- **Why:** this is what the issue requires. Staff accounts are seeded and administered by FlyRes, and `updateOwnProfile` refuses any role but `CUSTOMER`. The read-only card still lets staff check their details.

### D4. Every password error at once

- **Options:**
  - A. Check the current password first and stop there.
  - B. Check all three fields and report every error together.
- **Decision:** B.
- **Why:** it matches every other form in FlyRes (`ValidationErrors`).
  - A wrong current password isn't a security leak here: the user is already logged in, so the message can be specific, unlike the login failure.
  - "Same as current" is only checked when the new password meets the policy, which avoids a second message on the same field.

### D5. Re-read the credentials, and always use a new salt

- **Options:**
  - A. Verify against data held in the session.
  - B. Load the stored hash from the database by the actor's id, and hash the new password with `PasswordHasher.hash`.
- **Decision:** B.
- **Why:** the session never holds credentials, and an email changed by an agent meanwhile can't make the lookup miss. `PasswordHasher.hash` always draws a fresh random salt, so the stored hash and salt both change. `changePassword_valid_updatesHashAndSalt` checks both, and that the old password no longer logs in.

### D6. Keep the session and the top bar in step

- **Options:**
  - A. Leave the session's user stale until the next login.
  - B. Swap in the returned `Customer` (`AppSession.refreshUser`, which only accepts the same account id) and redraw the top bar (`SceneRouter.refreshUser`).
- **Decision:** B.
- **Why:** the top bar must show the new name right away, as the issue requires. Later control calls also get the current email and name rather than stale ones. The change stays in the UI layer and needs no backend session.

## Consequences

- Customers created by an agent can replace their temporary password, which closes the gap noted in ADR-0012 D7.
- Forcing a password change on first login and email-based reset remain out of scope.
- An email change takes effect for the next login at once, as with an agent's edit (ADR-0013).

## Verification

- **`AuthenticationControllerTest`, 8 new:**
  - `changePassword_valid_updatesHashAndSalt` (the old password fails with the generic message, the new one works), `_staff_canChangeTheirOwn`.
  - `_wrongCurrent_…`, `_sameAsCurrent_…`, `_weak_…`, `_confirmationMismatch_…`.
  - `_everythingWrong_reportsEveryFieldAndKeepsPassword`, `_withoutUser_throwsAccessDeniedException`.
- **`CustomerManagementControllerTest`, 5 new:**
  - `updateOwnProfile_customer_updates` (the agent then sees the new phone in the profile);
  - `_emailTakenByOther_…`, `_blankPhone_clearsPhone`, `_asAgent_throwsAccessDeniedException` (agent and admin);
  - `createdCustomer_canReplaceTheTemporaryPassword`.
- **`SqliteUserRepositoryTest`:** `updatePassword_existingUser_replacesHashAndSaltOnly`.
- **By hand:** `rm -rf ~/.flyres && ./gradlew run`.
  1. As Maya, open My account and change the password. A wrong current password shows an error under the field, and success shows a toast and clears the fields.
  2. Log out. `Customer#2026` now fails, and the new password works.
  3. Edit Maya's phone and last name. The top bar updates.
  4. As the agent, Maya's profile shows the new phone, and the agent's own My account is read-only apart from the password.
