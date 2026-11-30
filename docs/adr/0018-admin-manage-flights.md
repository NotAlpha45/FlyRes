# ADR-0018: Admin — add flights and update flight details

- **Status:** Accepted
- **Date:** 2026-11-29
- **Issue:** FLY-19 (#21)
- **Control(s):** `FlightManagementController` (extended)

## Context

Spec §3.4 asks for administrators to "add flights and update existing flight details", and §2.1 to "update schedules". Aircraft (FLY-17, ADR-0016) and routes (FLY-18, ADR-0017) now exist. A flight ties a number, a route and an aircraft to a time slot and a price, and owns one seat per position of the aircraft's layout.

Rules that constrain the design:

- `CLAUDE.md` says creating a flight generates one `Seat` row per seat (`rows × seatsPerRow`, labelled `1A`, `1B`, …).
- There is one price per flight, and a reservation stores the amount paid, so later price changes never affect it.
- Flights are never deleted. Archiving is FLY-20.
- The schema enforces `UNIQUE (flight_number, departure_time)`, `CHECK (arrival_time > departure_time)` and `CHECK (price_cents > 0)`.
- Every multi-step write goes through `TransactionRunner`.

## Feature overview

- **Flights** (admin sidebar) lists flights in a date range, by default today plus 30 days. A status filter offers All, Scheduled, Departed or Archived. Each row shows:
  - the flight, airline, route, times, duration and price;
  - seats left and a **Load** of booked / seats;
  - a status badge: Scheduled, Departed or Archived.

  Only scheduled flights that haven't departed have an **Edit** button.
- **New flight** opens the flight form:
  - the flight number;
  - a route picker;
  - an aircraft picker, showing registration, model, airline and capacity;
  - departure and arrival, each a date plus an "HH:mm" time (arrival follows the departure date until changed);
  - the price in dollars.
- **Errors under each field:**
  - a bad number pattern;
  - a number whose prefix isn't the aircraft's airline: "C-GWSA belongs to WestJet, so its flight numbers start with WS.";
  - a departure in the past;
  - arrival not after departure, or more than 20 hours later;
  - a price outside $0.01–$10,000;
  - the same number already departing at that time;
  - an aircraft already flying: "C-FDAC is already flying AC214 at that time.".
- The view itself reports text it can't read, before calling the control: a time like "2pm", or a price like "abc" or "12.345".
- **Edit** shows the same form:
  - the number, route and aircraft are read-only;
  - if anyone is booked, a note says "2 passengers are booked on this flight. They keep the price they paid; tell them about schedule changes.";
  - only the times and the price can change.
- **On success**, a toast says "Created WS205 on Mon 30 Nov, 14:00." and the screen returns to Flights with the same filters.
- **Visibility:** new flights appear in customer search immediately, with every seat free.

## Design

| Layer | Class | Responsibility |
| --- | --- | --- |
| `<<boundary>>` | `ManageFlightsViewController`, `FlightFormViewController` (`ui.view.admin`) | Filters and table; new/edit form; turns text into cents and times; one control call per action. |
| `<<control>>` | `FlightManagementController` | `listFlights`, `createFlight`, `updateFlight` (`ADMIN` only): every rule above. |
| Entity | `Flight.isEditable(Clock)` | SCHEDULED and not departed. |
| Records | `FlightRequest`, `FlightUpdate`, `FlightStatusFilter` (`domain.flight`); `FlightSummary` gains `seatCount` and `bookedSeats()` | Form input, and the admin list rows. |
| Repository | `FlightRepository.findAllForAdmin`, `existsByNumberAndDeparture`, `findOverlappingFlight`, `insert`, `update`; `SeatRepository.insertForFlight` | Data access. |
| Data | `SqliteFlightRepository`, `SqliteSeatRepository` | The overlap query, and the seed's recursive seat generator with parameters. |

The constructor now also takes `FlightRepository` and `SeatRepository`. `FlyResBackend` wires the shared instances.

## Decisions

### D1. Flight and seats in one transaction

- **Options:**
  - A. Insert the flight, then its seats, separately.
  - B. Generate seats lazily when someone first opens the flight.
  - C. Insert both in one `TransactionRunner` transaction.
- **Decision:** C.
- **Why:** a flight without seats can't be booked and would show "Sold out", so the two must exist together. `createFlight_seatInsertFails_rollsBack` makes seat insertion fail and checks that no flight is left.
- **The checks inside the transaction:** the duplicate check and the overlap check run in it too, so nothing can slip in between check and insert.
- **Seat generation:** it reuses the recursive CTE from `seed.sql`, with the layout as parameters, so seeded and created flights label seats identically. A 60 × 10 aircraft gets 600 seats from one statement.

### D2. Route and aircraft are fixed after creation

- **Options:**
  - A. Allow changing the route or aircraft.
  - B. Allow only the departure, arrival and price to change.
- **Decision:** B.
- **Why:** the seats were generated from the aircraft's layout, and reservations point at those seats. A new aircraft would need a new seat map and would strand the booked seats. A new route would quietly send passengers somewhere else.
- **The number is fixed too:** it carries the airline's code, and passengers know their flight by it.
- **To move a flight:** archive it (FLY-20) and create a new one.

### D3. The overlap rule

- **Options:**
  - A. No overlap check.
  - B. A minimum turnaround time between flights.
  - C. Half-open `[departure, arrival)` ranges that may touch but not overlap, ignoring archived flights.
- **Decision:** C.
- **Why:** one aircraft can't fly two flights at once. B adds a rule the spec doesn't ask for.
  - Touching is allowed: a flight may leave the minute the previous one lands. `createFlight_touchingButNotOverlapping_succeeds` covers this.
  - Archived flights no longer fly, so they never block a slot (`createFlight_overlapWithArchivedFlight_succeeds`).
  - On update, the flight is excluded from its own check.
- **Implementation:** `findOverlappingFlight` returns the conflicting flight, not a boolean, so the message can name it: "C-FDAC is already flying AC214 at that time." This differs from the issue's suggested `hasOverlappingFlight` signature.

### D4. A price change never touches reservations

- **Options:**
  - A. Re-price existing reservations.
  - B. Change only `flights.price_cents`.
- **Decision:** B.
- **Why:** this is a project rule. A reservation stores `amount_cents` when it is paid, and refunds use that stored amount (ADR-0009). `updateFlight_price_doesNotChangeExistingReservations` compares every reservation's amount before and after.
- **The form says so:** a hint under the price field, plus the booked-passengers note.

### D5. Departed and archived flights are listed but read-only

- **Options:**
  - A. Hide them.
  - B. List them with a status, without an Edit button, and have the control refuse changes to them.
- **Decision:** B.
- **Why:** the issue asks for the full list. "Departed" is derived from the departure time, like everywhere else; the stored status stays `SCHEDULED`.
- **The rule lives in `Flight.isEditable(clock)`.** `updateFlight` throws `BookingException("Departed or archived flights can't be changed.")` for anything else. The missing Edit button is only cosmetic.

### D6. The flight's own seat count for "booked"

- **Options:**
  - A. Compute booked seats as the aircraft's current capacity minus free seats, as the schedule's Load column did.
  - B. Carry the flight's actual number of seats in `FlightSummary` and compute booked from that.
- **Decision:** B.
- **Why:** since ADR-0016 D1 an aircraft's layout can change while existing flights keep their seats. With A, the Load column and the "N passengers are booked" note would be wrong for those flights, and could even be negative.
- **The change:** `FlightSummary` gains `seatCount` (a second count in the same query) and `bookedSeats()`, and `FlightTable.load` now uses them. The FLY-16 schedule benefits too.

### D7. Parsing in the view, rules in the control

- **Options:**
  - A. Send raw text to the control.
  - B. Have the view turn text into values, reporting only unreadable text, and send typed values to the control, which owns every rule.
- **Decision:** B.
- **Why:** controls take typed values (`LocalDateTime`, `long` cents). Reading "$1,299.50" as 129950 cents is presentation, not a business rule (rule 6), and the issue asks for it in the UI.
- **What the view does not check:** zero, negative or too-large prices, past dates and missing values all reach the control and come back with its message.
- **Times are stored to the minute:** the control truncates seconds.

## Consequences

- Admins can grow the network end to end: aircraft, routes, flights. FLY-20 adds archiving on the same screen.
- **Limitations:**
  - Recurring schedules and time zones are out of scope. Times are local airport time, a documented simplification.
  - Changing a flight's times doesn't notify passengers; the form only reminds the admin.

## Verification

- **`FlightManagementControllerTest`, 30 new tests (59 in total):**
  - create: valid, with all 150 seats and found by search with 150 free; normalised number and seconds; red-eye;
  - create errors: prefix mismatch, bad patterns, arrival before departure, longer than 20 h, past departure, price out of range, unknown route and aircraft;
  - create conflicts: aircraft overlap with AC214's message; touching slots succeed; overlap with archived F8603 succeeds; duplicate number and departure; same number on another day succeeds;
  - create: seat insert fails and rolls back; agent and customer refused;
  - update: price leaves reservations alone; new times; own slot doesn't overlap itself; into another flight's slot refused; departed and archived refused (`BookingException`); unknown id; agent refused;
  - list: all, archived and scheduled filters, sorted; departed derived from the clock; booked seats; `to` before `from`; agent refused.
- **`SqliteSeatRepositoryTest`, 3 new:** `insertForFlight` labels for 12 × 10, 60 × 10 (600 seats, last `60J`) and 1 × 1.
- **By hand:** `rm -rf ~/.flyres && ./gradlew run`, then log in as `admin@flyres.ca` and open **Flights**.
  1. Create WS205, YYC → YVR, C-GWSA, tomorrow 14:00–15:30, $199. Log in as a customer and search: it shows 150 seats left, and its seat map is the full 25 × 6.
  2. Try AC999 on C-GWSA, arrival before departure, a past departure, $0, and an overlap with AC214 on C-FDAC. Each shows an error under its field.
  3. Edit AC211's price. Search shows the new price, and Maya's trip keeps the old amount.
  4. Filter Archived: F8603 is listed with no Edit button.
