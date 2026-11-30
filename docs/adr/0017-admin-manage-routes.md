# ADR-0017: Admin — manage routes

- **Status:** Accepted
- **Date:** 2026-11-29
- **Issue:** FLY-18 (#20)
- **Control(s):** `FlightManagementController` (extended)

## Context

Spec §2.1 asks the system administrator to "manage routes and aircraft". Aircraft arrived in FLY-17 (ADR-0016). A route is a one-way connection between two seeded airports, and flights (FLY-19) are created on a route. Until now the 11 routes existed only in `seed.sql`.

Rules that constrain the design:

- Airports come from seed data only.
- The schema already enforces `UNIQUE (origin_airport_id, destination_airport_id)` and `CHECK (origin <> destination)`.
- Every multi-step write goes through `TransactionRunner`.
- Nothing that flights depend on is hard-deleted.
- Role checks live in the control.

## Feature overview

- **Routes** is a new admin-only sidebar entry. The table lists every route as "YYC · Calgary → YHZ · Halifax" with its number of upcoming scheduled flights, sorted by origin and then destination.
- The **Add route** card has these controls:
  - two airport pickers, showing code and city;
  - a ⇄ swap button;
  - "Also add the return route", ticked by default.
- **Add route** shows errors under the pickers:
  - a missing or unknown airport;
  - the same airport twice;
  - "This route already exists." when the outbound route is already there.
- The toast says "Added YYC → YHZ and YHZ → YYC.". If the return route already existed, it says "Added YHZ → YYZ. The return route already existed.".
- Routes can't be edited or deleted.
- Customers and agents don't see the screen, and every control method refuses them.

## Design

| Layer | Class | Responsibility |
| --- | --- | --- |
| `<<boundary>>` | `RoutesViewController` (`ui.view.admin`) | Airport pickers, swap, checkbox; one `addRoute` call; inline errors; toast built from the routes actually created. |
| `<<control>>` | `FlightManagementController` | `listRoutes`, `listAirports`, `addRoute` (`ADMIN` only). |
| Record | `RouteOverview` (`domain.flight`) | A route plus its upcoming-flight count. |
| Repository | `RouteRepository` (new); `AirportRepository` (reused) | `findAll(now)`, `findById`, `exists`, `insert`. |
| Data | `SqliteRouteRepository` | Routes with both airports, plus a correlated count of `SCHEDULED` flights after "now". |

`FlightManagementController`'s constructor now also takes `RouteRepository`, `AirportRepository` and `TransactionRunner`. `FlyResBackend` wires them.

## Decisions

### D1. No edit or delete

- **Options:**
  - A. Allow deleting routes that have no flights.
  - B. Allow editing a route's airports.
  - C. Neither.
- **Decision:** C.
- **Why:** flights point at a route, and a route is nothing but its two airports. Editing one would silently move every flight on it to another city pair. Deleting, even unused routes, goes against the project rule that nothing is hard-deleted.
- **The cost:** a route created by mistake stays in the list. It has no effect until a flight uses it.

### D2. The return route is optional and skipped if it exists

- **Options:**
  - A. Always add only the outbound route.
  - B. Add the return route and fail if it already exists.
  - C. Add the return route unless it already exists, and report which routes were created.
- **Decision:** C.
- **Why:** most routes are flown both ways, so one action saves a second form submission. Failing because the return exists would block a legitimate request.
  - The control returns the routes it actually created, so the screen can say "The return route already existed." instead of guessing.
  - A duplicate **outbound** route is still an error, because that is what the admin asked for.

### D3. Both inserts in one transaction

- **Options:**
  - A. Two separate inserts.
  - B. One `TransactionRunner` transaction containing the existence checks and both inserts.
- **Decision:** B.
- **Why:** "add with return" is one action, and a failure on the second insert must not leave half of it behind. `addRoute_returnInsertFails_rollsBackTheOutboundRoute` makes the second insert fail and checks that the outbound route isn't saved.
  - The duplicate check runs inside the transaction. Field validation (missing, unknown or same airport) runs before it, without touching the database.

### D4. Airport codes, normalised in the control

- **Options:**
  - A. Take airport ids from the pickers.
  - B. Take IATA codes, trimmed and upper-cased by the control.
- **Decision:** B.
- **Why:** it matches the issue's signature `addRoute(actor, originCode, destinationCode, includeReturn)` and flight search (ADR-0004). Lower-case or padded codes such as `" yyc "` are accepted whoever calls the control.
- **Why not the shared picker list:** the route form lists airports through `FlightManagementController.listAirports` (`ADMIN` only), so the screen calls only the control it belongs to rather than borrowing `FlightSearchController`.

## Consequences

- FLY-19 can create flights on any route, including new ones.
- Routes created by mistake can't be removed, per D1. Admins confirm the airports before adding.
- Airport management, distances and multi-leg routes remain out of scope.

## Verification

- **`FlightManagementControllerTest`, 11 new tests:**
  - `listRoutes_asAdmin_returnsSeededRoutes`, `listRoutes_asAgent_…`.
  - `addRoute_new_creates`, `addRoute_withReturn_createsBoth` (lower-case and padded codes), `addRoute_withReturnWhenReturnExists_createsOutboundOnly`.
  - `addRoute_duplicate_…`, `addRoute_sameAirport_…`, `addRoute_unknownAirport_…`, `addRoute_blankCodes_reportsBothFields`.
  - `addRoute_returnInsertFails_rollsBackTheOutboundRoute`, `addRoute_asAgent_throwsAccessDeniedException`.
- **`SqliteRouteRepositoryTest` (8 tests):**
  - order;
  - upcoming counts (15 scheduled flights in total; archived F8603 excluded);
  - insert, the duplicate and same-airport constraints, one-way `exists`, unknown id.
- **By hand:** `rm -rf ~/.flyres && ./gradlew run`, then log in as `admin@flyres.ca` and open **Routes**.
  1. Eleven routes are listed.
  2. Add YYC → YHZ with return. The toast names both routes and the list shows 13.
  3. YYC → YVR is refused as existing, and YYC → YYC as the same airport.
