# ADR-0014: Agent — book, cancel and change seats on behalf of a customer

- **Status:** Accepted
- **Date:** 2026-11-29
- **Issue:** FLY-15 (#17)
- **Control(s):** `BookingController` (role rule widened, `listReservationsForCustomer` added)

## Context

Spec §2.1 describes the flight agent as an "employee who manages bookings … modify reservations". §3.2 lists booking management. Until now only a customer could book (FLY-08, ADR-0007), cancel (FLY-10, ADR-0009) or change a seat (FLY-11, ADR-0010), and only for themselves. The flight details screen even had a "coming soon" tooltip for agents. FLY-12 to FLY-14 gave agents a customer profile, so it is the natural starting point for acting on a customer's behalf.

Rules that constrain the design:

- Role checks live in the control (rule 7). A hidden button is cosmetic.
- `BookingController` is a fixed control class, and the sequence diagrams map the booking use cases to its methods.
- The business rules must be **exactly** the customer's:
  - seat free;
  - one seat per customer per flight;
  - price guard;
  - payment in the same transaction;
  - cancel means a full refund;
  - modify means a seat change only.
- An agent must never reach a staff account as a "customer" (ADR-0011, D2).
- An admin never books (`CLAUDE.md`: admins manage flights and promotions).

## Feature overview

- On a customer's profile, an agent has three new actions:
  - **Book a flight** opens Search flights in "on behalf of" mode.
  - **Change seat** (upcoming trips only) opens the existing Change seat screen with neutral wording ("The current seat is 12A … the fare stays …"). Back and success return to the profile.
  - **Cancel** (upcoming trips only) asks for confirmation with the exact refund, "Cancel Maya Patel's trip WS101 … $329.00 will be refunded in full to the card ending 4242." It then refreshes the profile.
- While the "on behalf of" flow is open, a banner under the top bar says **Booking for Omar Haddad** with a **Stop** link. It shows on search, flight details, payment and confirmation.
  - Continue on the seat map is enabled for the agent.
  - The payment form is prefilled with the customer's name. The agent types the customer's card, and may change the cardholder name.
  - On the confirmation screen, **Back to customer** replaces View my trips and returns to the profile, whose Trips table shows the new booking. The trip also appears in the customer's own My trips.
- The flow ends in any of these ways, and the next search is then a normal one:
  - **Stop**, which returns to the customer's profile;
  - any sidebar click, including Search flights;
  - going to any screen outside the flow;
  - logging out.
- An agent outside the flow still can't continue to payment. The tooltip says to start from a customer's profile.

## Design

| Layer | Class | Responsibility |
| --- | --- | --- |
| `<<boundary>>` | `CustomerProfileViewController` | Book a flight, plus Cancel and Change seat per upcoming trip. |
| `<<boundary>>` | `FlightDetailsViewController`, `PaymentViewController`, `BookingConfirmationViewController` | Read the "booking for" customer from the session. |
| `<<boundary>>` | `ChangeSeatViewController` | Accepts a return action. |
| `<<boundary>>` | `AppShellViewController` | Shows the banner. |
| UI state | `AppSession.bookingFor` | The customer the agent is booking for. UI-only, never sent to or held by the backend. |
| UI state | `SceneRouter.BOOKING_FLOW` | The screens that keep it. |
| UI component | `TripTable.addActionColumn(text, shownFor, action)` | A per-row button shown only when a condition holds. |
| `<<control>>` | `BookingController` | `book`, `getReservation`, `cancelReservation` and `changeSeat` now allow `AGENT`. New `listReservationsForCustomer`. One private `requireCanActFor` rule. |
| Repository | `UserRepository.findById` (reused) | Lets the control check that an agent's target is a customer. |

How `book(agent, request)` runs:

1. `Access.require(CUSTOMER, AGENT)`.
2. `requireCanActFor(agent, request.customerId())`: the target must be an existing `Customer`, or it throws `NotFoundException`.
3. In one transaction, the existing checks run: flight available, seat on flight and free, `hasConfirmedOnFlight(request.customerId())`, price guard.
4. The payment is processed, then the reservation is inserted with `customerId = request.customerId()`.

Before this change the reservation's customer was the actor. It is now the request's customer, which is the same value for a customer.

## Decisions

### D1. Reuse the customer methods with a role rule, not separate agent methods

- **Options:**
  - A. Add `bookForCustomer`, `cancelForCustomer` and the like.
  - B. Add a new `AgentBookingController`.
  - C. Keep the same `BookingController` methods and widen who may call them, behind one helper.
- **Decision:** C.
- **Why:** the business rules are identical, so one code path guarantees they can't drift.
  - B would add a control class, which `CLAUDE.md` forbids without asking.
  - A would duplicate every rule or wrap the same code.
  - The sequence diagrams stay valid: only the actor's lifeline changes.
- **The helper:** `requireCanActFor(actor, customerId, notOwnMessage)` is the single place the rule lives. A customer may act only for their own id (`AccessDeniedException` otherwise). An agent may act for any id that is a `Customer`.
  - The role check (`Access.require`) still runs first in each method, so an admin is refused before anything is looked up.

### D2. An agent's unknown or staff target is "not found"

- **Options:**
  - A. Throw `AccessDeniedException`.
  - B. Throw `NotFoundException` with `CustomerManagementController.CUSTOMER_NOT_FOUND`.
- **Decision:** B.
- **Why:** this matches ADR-0011: customer management never reveals whether a staff account exists, and every unknown id fails the same way.
- **When the lookup runs:** for reservation-based methods the target is the reservation's customer, which is always a customer, so the lookup only matters for `book` and `listReservationsForCustomer`.

### D3. Keep "booking for" in the UI, end it by navigation

- **Options:**
  - A. A backend "acting as" session.
  - B. Pass the customer from screen to screen through every `show…` method.
  - C. `AppSession` holds it, and `SceneRouter` clears it on leaving the flow.
- **Decision:** C.
- **Why:** the issue says the selected customer is kept in a UI-side holder, never in the backend, and the backend has no sessions.
  - B would thread a parameter through search, details, payment and confirmation, and their existing restore paths.
  - In C the router owns the rule "leaving the flow ends it" in one place:
    - `BOOKING_FLOW` lists the four screens;
    - `goTo` to any other screen clears it;
    - the sidebar callback always clears it, so clicking Search flights starts afresh;
    - logout clears it.
- **Security:** every booking call still passes the real actor and the customer id, so the control re-checks the rule. A stale or forged "booking for" can't bypass it.

### D4. One banner in the shell

- **Options:**
  - A. A banner node in each of the four FXML files.
  - B. A banner in `AppShell.fxml`, shown by the router after each screen change.
- **Decision:** B.
- **Why:** one place to style and wire Stop, and the banner can't be forgotten on a screen. Stop returns to the customer's profile, the screen the flow started from.

### D5. Agent actions on the profile reuse the existing screens and dialog

- **Options:**
  - A. Open the customer's Trip details screen.
  - B. Add Cancel and Change seat buttons on the profile's Trips table, reusing `ConfirmDialog` and `ChangeSeatView`.
- **Decision:** B.
- **Why:** Trip details returns to My trips, which is a customer screen.
  - The table already lists the trips. A conditional action column shows the buttons only on upcoming (`CONFIRMED`) trips, and the control refuses the others anyway.
  - `ChangeSeatViewController.showTrip(trip, back)` takes the return action. The original `showTrip(trip)` keeps returning to Trip details, so the customer flow is unchanged.
- **Wording:** it switches from "your" to "the" when the trip isn't the actor's own.

### D6. `listReservationsForCustomer` beside `getCustomerProfile`

- **Options:**
  - A. Skip it, since the profile already gets trips from `getCustomerProfile`.
  - B. Add it, as the issue asks.
- **Decision:** B.
- **Why:** it is the booking-side query for "this customer's trips" under the booking role rule. An agent may call it for anyone, a customer for themselves, and an admin never. The issue lists it with its tests.
  - The profile screen keeps using the one `getCustomerProfile` call, so it still makes one control call per load (rule 6).
  - The method returns the same `ReservationSummary` list, newest departure first.

### D7. A wording difference for the duplicate-seat rule

- **Options:**
  - A. One message for both actors.
  - B. Phrase it for the actor.
- **Decision:** B.
- **Why:** the rule is the same `BookingException`, but "You already have a seat on this flight." would be wrong when an agent reads it. The agent sees "This customer already has a seat on this flight."

## Consequences

- Agents can now handle phone bookings end to end: find or create the customer, book, change the seat, cancel.
- Admins are refused by every booking method, which the tests cover.
- **Known limitations:**
  - No agent-specific pricing or rule overrides.
  - No booking for walk-in passengers without a profile (out of scope).
  - The use-case diagram isn't kept in `docs/diagrams/`, so its "Manage booking for customer" update belongs in the design document.

## Verification

- **`BookingControllerTest`:**
  - `book_asAgentForCustomer_createsReservationForThatCustomer`, `book_asAgentForStaffId_throwsNotFoundException` (staff id and unknown id, no payment).
  - `book_asAgentForCustomerAlreadyOnFlight_throwsBookingException`.
  - `book_asCustomerForSecondCustomer_throwsAccessDeniedException`, plus the existing `book_forAnotherCustomer_…` and `book_asAdmin_…`.
  - `getReservation_asAgent_returnsAnyCustomersTripWithPayment`.
  - `cancelReservation_asAgent_cancelsAndRefunds`, `cancelReservation_asAgentAlreadyCancelled_throwsBookingException`.
  - `changeSeat_asAgent_updatesSeat`.
  - `listReservationsForCustomer_asAgent_returnsCustomersReservations`, `_asCustomerOwnId_…`, `_asOtherCustomer_throwsAccessDeniedException`, `_asAgentForStaffId_throwsNotFoundException`, `_asAdmin_throwsAccessDeniedException`.
  - Every existing customer-path test is unchanged and green.
- **By hand:** `rm -rf ~/.flyres && ./gradlew run`, then log in as `agent@flyres.ca`.
  1. Customers → Omar → **Book a flight**. The banner reads "Booking for Omar Haddad".
  2. Search, pick a seat, pay with `4242 4242 4242 4242`, then **Back to customer**. Omar's Trips table has the booking.
  3. Log in as Omar and check My trips shows it.
  4. As the agent, open Maya and **Cancel** one trip. It is refunded.
  5. **Change seat** on another. The seat is updated.
  6. Start Book a flight and click the sidebar. The banner is gone.
