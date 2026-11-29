# ADR-0011: Agent — find customers and view their profiles

- **Status:** Accepted
- **Date:** 2026-11-28
- **Issue:** FLY-12 (#14)
- **Control(s):** `CustomerManagementController` (created here)

## Context

Spec §2 asks the system to "maintain customer information and payment records", and §3.3 lets a flight agent "view … customer details". Until now only customers could see their own trips, through My trips (FLY-09). This issue gives agents a **Customers** screen. FLY-13 (create), FLY-14 (edit) and FLY-15 (book for a customer) build on it, so its control and screens are the base of milestone M3.

Rules that constrain the design:

- Role checks live in the control (rule 7), and a view controller makes one control call per action (rule 6).
- The card number is never stored or shown beyond its last 4 digits.
- `COMPLETED` is derived from the departure time and never stored.
- `CustomerManagementController` is one of the fixed control classes, and this issue creates it.

## Feature overview

- **Customers** (sidebar, agents only) lists every customer and has a search box.
  - Typing searches after a 300 ms pause, and Enter searches at once.
  - It matches first name, last name, "first last", email or phone, ignoring case, sorted by last name and then first name.
  - The summary reads `1 customer match "pat"`. With no results the empty state reads `No customers match "xyz".`, or `No customers yet.` when the database has none.
- **Open**, or a double-click, shows the **Customer profile**:
  - a details card with name, email, phone and member-since date;
  - **Trips (n)**, using the same `TripTable` as My trips: code, flight, route, departure, seat, amount paid and a status badge;
  - **Payments (n)**: code, flight, amount, card as `•••• 4242`, a Paid or Refunded badge, and the paid and refunded times.
- **← Back to Customers** returns to the list with the same search.
- Customers and admins never see the sidebar item, and the control refuses them anyway.

## Design

| Layer | Class | Responsibility |
| --- | --- | --- |
| `<<boundary>>` | `CustomerListViewController`, `CustomerProfileViewController` | Read the search text or the chosen id, make one control call, show the result. |
| UI component | `PaymentRecordTable` (new), `TripTable` (reused) | Display tables with badges and empty states. |
| `<<control>>` | `CustomerManagementController` | `searchCustomers`, `getCustomerProfile`: `AGENT`-only role checks, the staff-id rule, trip ordering. |
| Records | `CustomerProfile` (`domain.user`), `PaymentRecord` (`domain.booking`) | Read models for the profile screen. |
| Repository | `UserRepository.searchCustomers`, `PaymentRepository.findRecordsByCustomer`, `ReservationRepository.findByCustomer` (reused) | Data access contracts. |
| Data | `SqliteUserRepository`, `SqlitePaymentRepository` | SQL: `LIKE … ESCAPE '\'` search; payment ⋈ reservation ⋈ seat ⋈ flight join. |

**Profile sequence.** `CustomerProfileViewController.showCustomer(id, query)` → `customers().getCustomerProfile(agent, id)`. The control then:

1. Checks the actor is an `AGENT`.
2. Calls `UserRepository.findById`. An unknown id, or a non-`Customer` user, throws `NotFoundException(CUSTOMER_NOT_FOUND)`.
3. Calls `ReservationRepository.findByCustomer`, maps each reservation with `summaryAt(clock)`, and sorts by newest departure.
4. Calls `PaymentRepository.findRecordsByCustomer`.
5. Returns a `CustomerProfile`.

## Decisions

### D1. The profile is one call that returns one `CustomerProfile`

- **Options:** the view makes three calls (customer, trips, payments); the control returns one bundle.
- **Decision:** `getCustomerProfile` returns a `CustomerProfile(customer, reservations, payments)` record.
- **Why:** rule 6 allows a view controller one control call per action. One call also gives a single role check, one place for the staff-id rule, and a sequence diagram with one message. Later issues (edit, book for a customer) can reload the profile with the same call.

### D2. Staff ids look like they don't exist

- **Options:** `AccessDeniedException` for an agent or admin id; `NotFoundException`.
- **Decision:** an unknown id and a staff id both throw `NotFoundException` with the same message, *"That customer could not be found."* Only the actor's role produces `AccessDeniedException`.
- **Why:** this screen manages customers, so a staff account is simply not one of its records. A distinct error would confirm that a staff account exists at that id. The view treats both cases the same way: a toast, then back to Customers.

### D3. Search runs in SQL with `LIKE`, and the wildcards are escaped

- **Options:** load all customers and filter in Java; full-text search; `LIKE '%query%'`.
- **Decision:** a single query matches `%query%` against first name, last name, `first || ' ' || last`, email and phone, for role `CUSTOMER` only. `escapeLike` escapes `\`, `%` and `_`, and the query uses `ESCAPE '\'`, so `%` or `_` typed by the agent match literally. A blank query matches everyone.
- **Why:** it keeps SQL in `data.sqlite` (rule 5), the role filter cannot be forgotten by a caller, and it needs no new dependency. Without escaping, searching `%` would list every customer.
- **Known limitations, accepted for the course scope:**
  - SQLite's `LIKE` ignores case for ASCII letters only, so `é` and `É` don't match each other.
  - Phone numbers match the stored text as typed: `403-555` finds `403-555-0142`, but `403555` does not. Normalising phones would need a schema change and a migration of the seed data.

### D4. Payments reach the profile as `PaymentRecord` read models

- **Options:** return `Payment` entities and look up each one's reservation and flight in the control (N+1 queries); a joined read model.
- **Decision:** `PaymentRepository.findRecordsByCustomer` runs one join (payments → reservations → seats → flights). It returns `PaymentRecord` rows with the booking code and flight number, newest payment first.
- **Why:**
  - It is one query with no N+1 lookups.
  - The record carries only what the screen shows, which includes the card's last 4 digits and nothing more, because nothing more is stored.
  - `Payment` stays the State-pattern entity and is not stretched into a display object.

### D5. Trips reuse `findByCustomer` and `summaryAt(clock)`

- **Context:** the issue says to reuse `ReservationRepository.findSummariesByCustomer` from FLY-09, but FLY-09 shipped `findByCustomer` plus `Reservation.summaryAt(clock)` instead.
- **Decision:** reuse those two. The control sorts the trips by newest departure first, so upcoming and recent trips lead.
- **Why:** the derived-`COMPLETED` rule stays in one place (`Reservation.statusAt`), and the injected `Clock` keeps tests deterministic. A single list sorted by departure suits an agent's overview better than My trips' three tabs.

### D6. The search runs on Enter or after a pause, and Back restores it

- **Decision:**
  - The view runs a search on Enter, or once typing pauses for 300 ms, using a `PauseTransition` restarted on each keystroke.
  - The profile remembers the query, and Back calls `CustomerListViewController.restoreSearch(query)`.
- **Why:** the debounce is presentation timing, not a business rule, so it belongs in the boundary. Each search is still exactly one control call. Restoring the query keeps the agent's place, the same pattern FLY-06 uses for flight search.

### D7. A `PaymentRecordTable` component, alongside `TripTable`

- **Decision:** a reusable `TableView<PaymentRecord>` with **Paid** and **Refunded** badges, styled `status-paid` and `status-refunded` in `flyres.css`. The profile's trips use the existing `TripTable`, which was built with this issue in mind.
- **Why:** the same look as My trips, no inline styles, and the table can be reused if a customer-facing payments view is ever added.

## Consequences

- FLY-13 (New customer), FLY-14 (Edit) and FLY-15 (Book a flight) add buttons in the places reserved in `CustomerListView.fxml` and `CustomerProfileView.fxml`, and add methods to `CustomerManagementController` or `BookingController`.
- Admins have no customer screens. That is out of scope by the spec's role split.
- Every search reads the users table. That is fine for a desktop app with a local database. A large deployment would need an index on names or full-text search.

## Verification

- `SqliteUserRepositoryTest`:
  - partial-name match, sorted by last name;
  - "first last" in any case;
  - email in another case;
  - phone as typed matches, and without dashes doesn't;
  - staff are excluded;
  - a blank or null query lists all customers, sorted;
  - `%`, `_` and `\` match literally;
  - `escapeLike`.
- `SqlitePaymentRepositoryTest`: records come newest first with code, flight, card and refund time; a customer with no payments gets an empty list; other customers' payments are excluded.
- `CustomerManagementControllerTest` (on the seed data):
  - search sorting, trimming and blank queries;
  - customers, admins and a missing actor are refused;
  - Maya: 2 confirmed trips and 2 completed payments on card 4242;
  - Omar: a cancelled trip and a refunded payment;
  - trips come newest departure first;
  - a new customer has empty lists;
  - admin and agent ids give "not found", and so does an unknown id.
- By hand: `rm -rf ~/.flyres && ./gradlew run`, then log in as `agent@flyres.ca` and walk through the FLY-12 acceptance criteria.
