# ADR-0016: Admin — manage aircraft

- **Status:** Accepted
- **Date:** 2026-11-29
- **Issue:** FLY-17 (#19)
- **Control(s):** `FlightManagementController` (created here)

## Context

Spec §2.1 gives the system administrator the job to "manage routes and aircraft". An aircraft's seat layout (`seatRows × seatsPerRow`) is what flight creation (FLY-19) will use to generate a flight's seats. Until now the fleet existed only in `seed.sql`.

This issue creates `FlightManagementController`, one of the fixed control classes in `CLAUDE.md`. FLY-18 (routes), FLY-19 (flights) and FLY-20 (archive) extend it.

Rules that constrain the design:

- Airlines and airports come from seed data only, with no management screens.
- Role checks live in the control (rule 7). A view controller calls one control method per action (rule 6).
- Nothing that flights depend on is hard-deleted.
- The schema's CHECK constraints allow 1–60 rows and 1–10 seats per row.

## Feature overview

- **Aircraft** is a new sidebar entry for administrators only. It lists the fleet with these columns:
  - registration, model, airline;
  - layout (`20 × 5`) and capacity;
  - the number of upcoming scheduled flights.
- **Add aircraft** opens a form card with these fields:
  - an airline picker;
  - registration and model;
  - rows and seats per row as spinners, with a live capacity preview.
- **Save** shows errors under each field:
  - **Registration:** required, must match the pattern `C-FDAC`, and must be unique. `c-fdac` is stored as `C-FDAC` and collides with the seeded one.
  - **Model:** required, at most 60 characters.
  - **Rows:** 1–60. **Seats per row:** 1–10.
  - **Airline:** must exist.
- On success, a toast says "Added C-GABC." and the new aircraft is selected in the table.
- **Edit** opens the same card prefilled.
  - If the aircraft has upcoming flights, a note says "Layout changes apply to new flights only. Existing flights keep their seats."
  - Changing the airline of an aircraft that has any flight is refused on the airline field.
- There is no delete: flights refer to aircraft.
- Customers and agents don't see the screen, and every control method refuses them.

## Design

| Layer | Class | Responsibility |
| --- | --- | --- |
| `<<boundary>>` | `AircraftViewController` (`ui.view.admin`) | Fleet table, add/edit form card, one control call per action, inline errors, toast. |
| `<<control>>` | `FlightManagementController` | `listAircraft`, `listAirlines`, `addAircraft`, `updateAircraft`: `ADMIN` only, field validation, the airline rule. |
| Records | `AircraftRequest`, `AircraftOverview` (`domain.flight`) | The form input, and a fleet row with its upcoming-flight count. |
| Repository | `AircraftRepository` (new); `AirlineRepository.findById` (added) | Fleet reads and writes; airline lookup by id. |
| Data | `SqliteAircraftRepository` | One query for the fleet with a correlated count of `SCHEDULED` flights after "now". `insert` / `update` return the stored aircraft with its airline. |

The new UI package is `ui.view.admin`, which FLY-18 and FLY-19 will reuse for Routes and Flights.

## Decisions

### D1. A layout change applies only to future flights

- **Options:**
  - A. Regenerate the seats of existing flights when the layout changes.
  - B. Refuse layout changes once the aircraft has flights.
  - C. Allow the change and keep each existing flight's seats as generated.
- **Decision:** C.
- **Why:** a flight's seats are a snapshot of the layout at the moment the flight was created, and reservations point at those seat rows.
  - A would orphan or move booked seats.
  - B would block a legitimate correction, such as a reconfigured cabin, for no gain.
  - The form says so when the aircraft has upcoming flights, and a test checks that flight 1 keeps its seat count after C-FDAC's layout changes.

### D2. The airline is fixed once the aircraft has flown anything

- **Options:**
  - A. Always allow changing the airline.
  - B. Never allow it.
  - C. Allow it only while the aircraft has no flights, in any status.
- **Decision:** C.
- **Why:** flight numbers carry the airline's code (`AC211` on an Air Canada aircraft, as FLY-19 enforces), so moving a flown aircraft to WestJet would make its history inconsistent. A brand-new aircraft entered under the wrong airline can still be corrected.
- **Archived flights count**, because they are still history.

### D3. Normalise in the control

- **Options:**
  - A. Upper-case the registration in the UI.
  - B. Upper-case it in the control before the uniqueness check.
- **Decision:** B.
- **Why:** the rule "registrations are unique regardless of case" must hold whoever calls the control. The control trims and upper-cases the registration and trims the model, then validates and checks uniqueness on the normalised value.

### D4. Validate every field before the database CHECKs

- **Options:**
  - A. Rely on the schema's CHECK and UNIQUE constraints and translate the SQL errors.
  - B. Check everything in the control and report all invalid fields at once.
- **Decision:** B.
- **Why:** the user sees every problem in one pass, under the right field, and SQL errors stay inside `data.sqlite`. The constraints remain as the final guard.

### D5. Spinners that don't clamp

- **Options:**
  - A. Spinners bounded to 1–60 and 1–10.
  - B. Editable spinners with a wider range (0–99), whose typed text is sent to the control as is.
- **Decision:** B.
- **Why:** a bounded spinner silently turns a typed `61` into `60`, so the admin never learns the limit, and the control's rule could never be seen in the UI.
  - With B, `61` reaches the control and comes back as "Use 1 to 60 rows." under the field.
  - Text that isn't a whole number is sent as 0, which the control reports the same way. There is no range rule in the view (rule 6).
  - Hints under the spinners give the limits up front.

### D6. Form card instead of a dialog or a separate screen

- **Options:**
  - A. A modal dialog.
  - B. A separate `ViewId`.
  - C. A card on the same screen, shown for Add or Edit.
- **Decision:** C.
- **Why:** the fleet stays visible while editing, inline errors work with the existing `FormValidator`, and there is no extra navigation. The issue allows a dialog or a side card.

## Consequences

- FLY-19 can now pick an aircraft and generate seats from `seatRows × seatsPerRow`.
- FLY-18 adds routes to the same control and screen package.
- Aircraft can't be retired or deleted, and there are no seat classes. Both are out of scope.
- Changing an aircraft's layout doesn't change the capacity shown for its existing flights. That is intentional, per D1.

## Verification

- **`FlightManagementControllerTest` (18 tests):**
  - `listAircraft_asAdmin_returnsSeededFleetWithCapacities`, `listAirlines_asAdmin_returnsSeededAirlines`, `listAircraft_asAgent_throwsAccessDeniedException`.
  - `addAircraft_valid_creates`, `_untrimmedLowerCase_isNormalised`.
  - `_duplicateRegistration_…`, `_badRegistrationPattern_…`.
  - `_layoutOutOfRange_…`, `_layoutAtTheLimits_succeeds`.
  - `_everythingMissing_reportsEveryFieldAndSavesNothing`, `_modelTooLong_…`, `_asAgent_throwsAccessDeniedException`.
  - `updateAircraft_layout_updates` (existing seats untouched).
  - `_changeAirlineWithFlights_throwsValidationException`, `_changeAirlineWithoutFlights_succeeds`.
  - `_registrationOfAnotherAircraft_…`, `_unknownId_throwsNotFoundException`, `_asAgent_…`.
- **`SqliteAircraftRepositoryTest` (9 tests):**
  - fleet order and layout;
  - upcoming counts that ignore archived flights;
  - insert, the duplicate guard, update, `existsByRegistration` with exclusion, `hasFlights`.
- **By hand:** `rm -rf ~/.flyres && ./gradlew run`, then log in as `admin@flyres.ca` and open **Aircraft**.
  1. Five aircraft are listed; the A220-300 has capacity 100.
  2. Add `C-GABC`, WestJet, Boeing 737-700, 22 × 6. It is listed with capacity 132.
  3. Try `c-fdac`, `CFDAC`, 61 rows and 11 seats per row. Each error shows under its field.
  4. Edit C-FDAC. The layout note shows, and switching it to WestJet is refused.
