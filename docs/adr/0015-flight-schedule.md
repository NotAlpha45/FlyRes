# ADR-0015: Flight schedule and passenger lists

- **Status:** Accepted
- **Date:** 2026-11-29
- **Issue:** FLY-16 (#18)
- **Control(s):** `FlightSearchController` (schedule), `BookingController` (passenger list)

## Context

Spec §2 asks the system to let users "view … flight schedules", and §2.1 gives the flight agent "view schedules". Customers already have flight search (FLY-05, ADR-0004), but search needs an origin and a destination. Agents and administrators need one view of *every* upcoming flight, with how full each one is, and who is on a given flight.

Rules that constrain the design:

- Archived and departed flights never appear in search or schedules.
- Role checks live in the control (rule 7), and a view controller makes one control call per action (rule 6).
- `COMPLETED` is derived and only `CONFIRMED` reservations hold a seat, so load counts confirmed reservations only.
- The seven control classes are fixed: no `ScheduleController`.
- Times are local airport time with no time-zone conversion.

## Feature overview

- A **Flight schedule** sidebar item appears for agents and administrators only. Customers don't have it, and the control refuses them anyway.
- The filters are:
  - **From** and **To** dates, defaulting to today and today + 7;
  - **Airline**, with "All airlines";
  - **Origin**, with "All origins".

  **Show schedule** runs the query.
- The results use the flight search table plus a **Load** column (`2 / 150`, confirmed seats over capacity), sorted by departure.
  - The title reads `12 flights · Sun 29 Nov 2026 – Sun 6 Dec 2026`.
  - The empty state reads "No scheduled flights match these dates and filters."
- A flight later today is listed. One that left this morning, or departs right now, isn't. Archived flights such as F8603 never appear.
- **Validation, shown inline:**
  - Missing dates.
  - From before today.
  - To before From.
  - A range longer than 31 days, counting both ends.
  - An unknown airline or origin code, reported on its field.
- **Selecting a flight** opens a **Passengers** card below the table:
  - a header with the flight number and route;
  - departure, load and passenger count;
  - a table of seat, passenger name, email and confirmation code;
  - "No passengers yet." when it's empty.

  Cancelled reservations don't appear, and their seats count as free in Load. Rows sort numerically, so 2C comes before 10A.

## Design

| Layer | Class | Responsibility |
| --- | --- | --- |
| `<<boundary>>` | `ScheduleViewController` (new, `ui.view.schedule`), `ScheduleView.fxml` | Read the filters, call `getSchedule` once, show inline errors; on selection call `listPassengers` once. |
| UI component | `FlightTable` (`addLoadColumn`, `load`) | The shared flight table, with the Load column added on demand. |
| `<<control>>` | `FlightSearchController.getSchedule` | `AGENT`/`ADMIN` check, date and filter validation, range → `[from 00:00, to + 1 day 00:00)`, drops departed flights. |
| `<<control>>` | `BookingController.listPassengers` | `AGENT`/`ADMIN` check, unknown flight → `NotFoundException`. |
| Records | `ScheduleQuery` (`domain.flight`), `PassengerEntry` (`domain.booking`) | The schedule request, and one passenger-list row. |
| Repository | `FlightRepository.findSchedule`, `ReservationRepository.findPassengers` | Data access contracts. |
| Data | `SqliteFlightRepository`, `SqliteReservationRepository` | `SCHEDULED` flights in a range with available seats; `CONFIRMED` reservations joined to seats and users, ordered by `CAST(seat_label AS INTEGER), seat_label`. |

## Decisions

### D1. Which control owns the schedule and the passenger list

- **Options:**
  - A. A new `ScheduleController`.
  - B. Both in `FlightSearchController`.
  - C. The schedule in `FlightSearchController` and the passenger list in `BookingController`.
- **Decision:** C, which the issue also prescribes.
- **Why:** the control set is fixed, so A needs approval and would split flight queries across two classes.
  - The schedule is a *query over flights*. It reuses the same `FlightSummary`, available-seat count and "never archived or departed" rule as search, so it belongs with `searchFlights`.
  - The passenger list is a *query over reservations*, the aggregate `BookingController` already owns (`listMyReservations`, `getReservation`). Its repository is `ReservationRepository`.
  - This keeps each control coupled to the repositories it already uses. The sequence diagrams stay one use case per control.

### D2. Excluding departed flights

- **Options:**
  - A. Shift the SQL lower bound to "now".
  - B. Query from the start of the first day, then filter with `Flight.isDeparted(clock)`.
- **Decision:** B.
- **Why:** `searchFlights` already uses this method, so "departed" has one definition (departure at or before now) for both screens. The injected `Clock` makes it testable: in the fixture, a flight departing exactly now is excluded.
  - With A, the `yyyy-MM-ddTHH:mm` string comparison would need care at the minute boundary.

### D3. Range rules

- **Options:**
  - A. An open-ended range.
  - B. Both dates required and at most 31 days, counting both the first and last day.
- **Decision:** B.
- **Why:** the issue asks for a 31-day cap. Counting both ends matches what the agent sees in the two pickers: today → today + 30 is allowed, today → today + 31 is not.
  - Errors go on `from` (missing, past) and `to` (missing, before from, too long). The pickers can't be blank-checked in the view (rule 6), so the control reports both missing dates at once.

### D4. Load = confirmed seats over capacity

- **Options:**
  - A. A new count column in SQL.
  - B. Derive it from the existing `FlightSummary.availableSeats` and `Aircraft.capacity()`.
- **Decision:** B.
- **Why:** `availableSeats` already counts seats without a `CONFIRMED` reservation, so cancelled seats count as free. Load is `capacity − available`, formatted in the UI (`FlightTable.load`), with no new domain field.

### D5. Opening airports and airlines to administrators

- **Options:**
  - A. Keep `listAirports`/`listAirlines` limited to customers and agents, and add separate schedule lookups.
  - B. Allow `ADMIN` on the existing lookups.
- **Decision:** B.
- **Why:** the schedule's Origin and Airline filters need these lists for admins too. They are read-only reference data from the seed.
  - Duplicating them as schedule-only methods would add API for no rule.
  - Flight management (FLY-19) will need the same lists.
  - **Superseded test:** FLY-05's test `listAirports_asAdmin_throwsAccessDeniedException` now checks that admins get the lists, and a null actor is still refused.
  - `searchFlights` itself stays customer and agent only.

### D6. The passenger list as a panel, not a dialog or a new screen

- **Options:**
  - A. A modal dialog.
  - B. A separate screen.
  - C. A card below the schedule that follows the table selection.
- **Decision:** C.
- **Why:** agents scan several flights in a row. A panel that follows the selection needs no extra navigation, while a dialog blocks the table and a separate screen loses the filter state.
  - The card is hidden until a flight is selected, and again after each new query.

### D7. Ordering passengers by seat

- **Options:**
  - A. Order by `seat_label` as text, which puts 10A before 2A.
  - B. Sort in Java with `Seat.MAP_ORDER`.
  - C. `ORDER BY CAST(seat_label AS INTEGER), seat_label` in SQL.
- **Decision:** C.
- **Why:** SQLite's `CAST` reads the leading row number of a label such as `12A`. Within a row, labels differ only by their letter, so the text comparison finishes the order.
  - The query stays a straight row mapping, and all SQL remains in `data.sqlite`.

## Consequences

- Agents and admins get the schedule now. FLY-19, admin flight management, can reuse `findSchedule` and the Load column.
- Passenger lists show the customer's *profile* name and email, not the cardholder name typed at payment (ADR-0013, D6).
- **Limitations:**
  - No export or printing of manifests.
  - No editing from the schedule.
  - The list isn't refreshed live: reselect the flight or run the schedule again to see new bookings.

## Verification

- **`FlightSearchControllerTest`:**
  - `getSchedule_defaultRange_returnsUpcomingSorted`, `_asAdmin_returnsEveryRoute`.
  - `_excludesDepartedToday`, `_excludesArchived`.
  - `_airlineFilter_returnsOnlyThatAirline`, `_originFilter_…`, `_load_countsConfirmedSeatsOnly`.
  - `_rangeCrossingMonthBoundary_works`, `_thirtyOneDays_isAllowed`, `_rangeTooLong_…`.
  - `_toBeforeFrom_…`, `_fromInThePast_…`, `_missingDates_…`, `_unknownAirlineAndOrigin_…`.
  - `_asCustomer_throwsAccessDeniedException`.
  - `listAirportsAndAirlines_asAdmin_…`, `listAirports_noUser_…`.
- **`BookingControllerTest`:**
  - `listPassengers_flightWithBookings_returnsConfirmedOnlySortedBySeat`, `_asAdmin_…`, `_flightWithoutBookings_returnsEmpty`.
  - `_unknownFlight_throwsNotFoundException`, `_asCustomer_throwsAccessDeniedException`.
- **`SqliteFlightRepositoryTest`:** four `findSchedule` tests covering sort, range bounds, filters and available seats.
- **`SqliteReservationRepositoryTest`:** three `findPassengers` tests, including numeric row order on the seed data (WS101: 2C, 10A, 12A Maya `MK7Q2D`, 12B Omar `OM3H8P`).
- **By hand:** `rm -rf ~/.flyres && ./gradlew run`.
  1. As `agent@flyres.ca`, and then as `admin@flyres.ca`, open Flight schedule. The next 7 days of seeded flights appear, sorted, and F8603 is absent.
  2. Filter Airline = WestJet. Only WS flights remain.
  3. Select WS101 (day + 2). Maya is on 12A with `MK7Q2D`, and Omar on 12B with `OM3H8P`.
  4. Set To 40 days ahead, or before From. An inline error appears on To.
  5. As a customer, check that the sidebar has no Flight schedule item.
