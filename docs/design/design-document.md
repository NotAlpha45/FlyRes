# FlyRes — Design Document

ENSF 614 term project, University of Calgary, Fall 2026.

| | |
| --- | --- |
| **Group** | 16 |
| **Members** | Arman Hossain Dipu Khan<br>Maheen Mashrur Hoque<br>Lila Sanjay Kumar Gorlie |
| **System** | FlyRes, a desktop flight reservation system |
| **Stack** | Java 21, JavaFX 21 with the AtlantaFX Primer Light theme, SQLite (embedded) |
| **Source of every diagram** | `docs/diagrams/*.puml` (PlantUML), rendered with `./gradlew renderDiagrams` |
| **Design decisions** | `docs/adr/`: one Architecture Decision Record per feature (see [§11](#11-design-rationale-architecture-decision-records)) |

## Contents

1. [Introduction](#1-introduction)
2. [Functional processes and activity diagrams](#2-functional-processes-and-activity-diagrams) (spec §7.1 A)
3. [Use cases](#3-use-cases) (B)
4. [Use-case scenarios](#4-use-case-scenarios) (C)
5. [Sequence diagrams](#5-sequence-diagrams) (D)
6. [State-transition diagrams](#6-state-transition-diagrams) (E)
7. [Class diagrams and design patterns](#7-class-diagrams-and-design-patterns) (F)
8. [Package diagram](#8-package-diagram) (G)
9. [Traceability](#9-traceability)
10. [Non-functional requirements](#10-non-functional-requirements)
11. [Design rationale: Architecture Decision Records](#11-design-rationale-architecture-decision-records)
12. [Appendix: database schema](#12-appendix-database-schema)

---

## 1. Introduction

### 1.1 Purpose

FlyRes lets travellers find and book flights, and lets an airline's staff look after customers and flights. It is a single-user desktop application. One person at a time logs in, and their role decides what they can do. All data lives in an embedded SQLite database on the same computer, so the program runs with no server.

### 1.2 Roles

| Role | Who | What they can do |
| --- | --- | --- |
| **Customer** | A traveller. Registers from the login screen, or an agent creates the profile. | Search flights by origin, destination, date and airline. See a flight's seat map. Book a seat and pay by card. View their trips. Cancel a trip (full refund). Change seat on the same flight. Receive monthly promotions. |
| **Flight agent** | Airline staff working with customers, e.g. by phone. | Find customers. View and edit a customer's details and payment records. Create a customer profile with a temporary password. Book, cancel and change seats **on behalf of** a customer. View flight schedules and passenger lists. |
| **System administrator** | Airline staff managing the network. | Add, update and archive ("remove outdated") flights. Manage routes, aircraft and schedules. Create and schedule monthly promotions. View flight schedules and passenger lists. |

Every rule about who may do what is checked in the business layer, not only by hiding buttons (see [§10](#10-non-functional-requirements)).

### 1.3 Scope and simplifications

- **Payment is simulated.** A card number is checked with the Luhn algorithm, the expiry must be in the future and the CVV must have 3 digits. Any number ending in `0002` is declined so the failure path can be shown. Only the cardholder name and the last 4 digits are stored, never the full number or the CVV.
- **One cabin class and one price per flight.** The price paid is stored with each reservation, so later price changes never affect existing bookings.
- **The customer is the passenger.** One booking is one seat for the logged-in customer, or for the customer an agent is acting for.
- **Local airport time.** Times are stored without time zones; this is a documented simplification.
- **Nothing is hard-deleted.** Flights and promotions are archived, and reservations and payments keep their history (cancelled, refunded).

### 1.4 Architecture at a glance

FlyRes is built in three layers, using the boundary–control–entity (BCE) stereotypes:

- **Presentation** (`com.flyres.ui.*`, frontend module): JavaFX screens. Each screen has an FXML file and a `*ViewController`, the `<<boundary>>`. For each user action, a view controller reads the input, calls **one** control method, then shows the result or the error. A screen that shows data from several sources, such as Home, makes one read call per source.
- **Business logic** (`com.flyres.control`, `com.flyres.domain`, `com.flyres.FlyResBackend`, backend module):
    - One `<<control>>` class per major use case: `AuthenticationController`, `FlightSearchController`, `BookingController`, `PaymentController`, `CustomerManagementController`, `FlightManagementController` and `PromotionController`.
    - `<<entity>>` domain classes.
    - The `FlyResBackend` facade, the UI's only entry point.
- **Data** (`com.flyres.repository`, `com.flyres.data`, `com.flyres.data.sqlite`): repository interfaces, with SQLite implementations as the only place that holds SQL.

The layering is enforced by an automated test (`ArchitectureTest`), described in [§8](#8-package-diagram).

---

## 2. Functional processes and activity diagrams

### 2.1 Major processes

1. **Log in, register, log out.**
    - On first launch FlyRes creates its database and loads demo data.
    - A user logs in with email and password. A failed attempt always shows the same message, "Email or password is incorrect.", so it never reveals whether an email is registered.
    - Customers can create an account from the login screen. Passwords are stored as salted PBKDF2 hashes.
    - After login, the sidebar shows the screens for the user's role.
2. **Search for and select a flight.**
    - The user picks origin and destination airports, and optionally a date and an airline.
    - FlyRes lists the scheduled flights that haven't departed, soonest first. Archived and departed flights never appear.
    - Selecting a flight shows its details and a seat map with the taken seats disabled.
3. **Book a flight.**
    - After picking a free seat, the user pays by card.
    - Booking is **one database transaction**:
        - check the flight is still available;
        - check the seat belongs to this flight and is still free;
        - check the traveller has no seat on this flight yet;
        - if an offer was selected, check it is still available for this flight;
        - check the fare hasn't changed;
        - take the payment;
        - save a confirmed reservation with a unique 6-character confirmation code and the amount paid.
    - If anything fails, nothing is saved.
4. **Make a payment.** The card details are validated, then the simulated issuer approves or declines. An approved payment is recorded with the reservation, keeping only the last 4 digits.
5. **Manage a booking.**
    - **Cancel** sets the reservation to cancelled, frees the seat and refunds the amount paid in full, all in one transaction.
    - **Change seat** moves the reservation to another free seat on the same flight. The price, payment and confirmation code don't change.
    - Departed (completed) and cancelled trips can't be changed.
6. **Agent customer service.** An agent can:
    - find customers by name, email or phone;
    - open a customer's profile, with trips and payment records;
    - edit the customer's details;
    - create a new customer with a temporary password, shown once;
    - book, cancel and change seats on the customer's behalf.
7. **Schedules.** Agents and administrators view upcoming flights in a date range, with each flight's load (booked / capacity) and passenger list.
8. **Flight administration.** Administrators manage the network:
    - **Aircraft:** add an aircraft and edit its registration, model and seat layout. A layout change applies only to flights created afterwards, and the airline is fixed once the aircraft has flown.
    - **Routes:** add one-way routes between seeded airports, optionally with the return route, in one transaction.
    - **Flights:** list every flight in a date range (scheduled, departed or archived). Create a flight, which generates one seat per position of the aircraft's layout in the same transaction. Change a scheduled flight's times and price; a price change never changes what passengers already paid. An aircraft can't fly two flights at once.
    - **Remove outdated flights:** archive any non-archived flight. Upcoming confirmed reservations are cancelled and refunded in the same transaction; departed trips and payments remain unchanged.
9. **My account.** Any user changes their own password (current password required; a new hash and salt are stored). Customers also edit their own contact details, with the same rules as an agent's edit.
10. **Home dashboards.** After login each role lands on its own Home:
    - a customer sees their next trip, the number of upcoming trips and this month's offers;
    - an agent sees today's remaining departures with their load, and a customer search;
    - an administrator sees today's and the next 30 days' scheduled flights, this and next month's promotions, and shortcuts to New flight and New promotion.

    Home only reads through existing control methods and is rebuilt each time it opens.

11. **Promotions.**
    - Administrators create promotions, schedule each for a month, edit them before any customer has seen them, and archive them.
    - A promotion is news only, or carries a percentage discount, optionally limited to one route.
    - On a customer's first login of the month, FlyRes delivers up to three of that month's promotions.
    - At payment, the customer (or an agent booking for them) can apply a delivered discount that covers the flight's route. The backend recomputes the fare before charging it (ADR-0024).

The four activity diagrams below cover processes 1–4 with their error branches.

### 2.2 Activity 1 — Log in

![Activity diagram: log in](../diagrams/out/activity-login.svg)

Error branches:

- blank fields;
- unknown email or wrong password (one message for both);
- invalid registration fields;
- an email that is already registered.

### 2.3 Activity 2 — Browse for and select a flight

![Activity diagram: browse for and select a flight](../diagrams/out/activity-browse-flight.svg)

Error branches:

- invalid criteria, shown under each field;
- no matching flights (empty state);
- a flight that departed or was archived after the search;
- a sold-out flight.

### 2.4 Activity 3 — Book a flight

![Activity diagram: book a flight](../diagrams/out/activity-book-flight.svg)

Error branches, each rolling back the transaction:

- flight no longer available;
- seat not on this flight;
- seat just taken;
- traveller already booked on the flight;
- offer no longer available for this flight;
- fare changed;
- payment invalid or declined.

### 2.5 Activity 4 — Make a payment

![Activity diagram: make a payment](../diagrams/out/activity-make-payment.svg)

Error branches:

- invalid card fields, all reported at once;
- card declined (number ending in `0002`).

---

## 3. Use cases

### 3.1 Use-case diagram

![Use-case diagram](../diagrams/out/use-case-diagram.svg)

The diagram covers every requirement in spec §3.1–3.7. `User` generalises the three roles for Log in, Log out and Manage my account. The abstract actor **Customer or agent** (the same name as the activity diagrams' swimlane) generalises Customer and Flight agent for the booking use cases. Monthly promotion delivery is triggered by a customer's first login in a month; the injected `Clock` supplies the month but is not a separate external actor. The relationships are:

- **Book a flight** `<<include>>` **Select a seat** and **Make a payment**; **Make a payment** `<<include>>` **Record payment**.
- **Apply monthly offer** `<<extend>>` **Book a flight** when the customer selects a delivered offer eligible for the route.
- **Cancel a reservation** `<<include>>` **Refund payment**. A refund `<<extend>>` **Remove outdated flight** only when the flight is upcoming and has confirmed reservations.
- **Customer or agent** is associated with **Search flights**, **View flight details**, **Book a flight**, **Apply monthly offer**, **View booking history**, **Cancel a reservation** and **Modify a reservation**. A customer runs them for themself; an agent runs them on a customer's behalf, under the same business rules, as the note on the diagram says.
- **View flight details** `<<extend>>` **Search flights**; **View passenger list** `<<extend>>` **View flight schedules**.
- **Receive monthly promotions** `<<extend>>` **Log in**, on a customer's first login of the month. It shows up to 3 of the month's scheduled promotions, chosen once per month and never shown to staff.

### 3.2 Use cases and where they are realised

| Use case | Actors | Control method(s) | Status |
| --- | --- | --- | --- |
| Log in / Log out | All | `AuthenticationController.login`; `SceneRouter.logout` (UI) | Done (FLY-04) |
| Manage my account | All (profile: Customer) | `AuthenticationController.changePassword`; `CustomerManagementController.updateOwnProfile` | Done (FLY-26) |
| Register an account | Customer | `AuthenticationController.registerCustomer` | Done (FLY-04) |
| Search flights | Customer, Agent | `FlightSearchController.searchFlights` | Done (FLY-05) |
| View flight details and seat map | Customer, Agent | `FlightSearchController.getFlightDetails` | Done (FLY-06) |
| Book a flight (Select a seat, Make a payment, Record payment) | Customer, Agent | `BookingController.book` → `PaymentController.processPayment`, `recordPayment` | Done (FLY-07, FLY-08) |
| View booking history | Customer, Agent | `BookingController.listMyReservations` (customer), `listReservationsForCustomer` (agent), `getReservation` | Done (FLY-09) |
| Cancel a reservation (Refund payment) | Customer, Agent | `BookingController.cancelReservation` → `PaymentController.refund` | Done (FLY-10) |
| Modify a reservation (change seat) | Customer, Agent | `BookingController.changeSeat` | Done (FLY-11) |
| View customer details and payment records | Agent | `CustomerManagementController.searchCustomers`, `getCustomerProfile` | Done (FLY-12) |
| Create customer profile | Agent | `CustomerManagementController.createCustomer` | Done (FLY-13) |
| Edit customer details | Agent | `CustomerManagementController.updateCustomer` | Done (FLY-14) |
| Book, view, cancel and modify trips for a customer | Agent | `BookingController.book`, `cancelReservation`, `changeSeat`, `listReservationsForCustomer` | Done (FLY-15) |
| View flight schedules, View passenger list | Agent, Admin | `FlightSearchController.getSchedule`; `BookingController.listPassengers` | Done (FLY-16) |
| Manage aircraft | Admin | `FlightManagementController.listAircraft`, `addAircraft`, `updateAircraft` | Done (FLY-17) |
| Manage routes | Admin | `FlightManagementController.listRoutes`, `addRoute` | Done (FLY-18) |
| Add flight, Update flight details | Admin | `FlightManagementController.listFlights`, `createFlight`, `updateFlight` | Done (FLY-19) |
| Remove outdated flight | Admin | `FlightManagementController.previewArchive`, `archiveFlight` | Done (FLY-20) |
| Manage promotions | Admin | `PromotionController.listPromotions`, `createPromotion`, `updatePromotion`, `archivePromotion` | Done (FLY-21) |
| Receive monthly promotions | Customer | `PromotionController.getPromotionsForLogin`, `listMyPromotions` | Done (FLY-22) |
| Apply a monthly offer | Customer, Agent for a customer | `PromotionController.listApplicablePromotions`; `BookingController.book` → `PromotionController.discountedFare` | Done (FLY-22, ADR-0024) |

---

## 4. Use-case scenarios

**Notation (spec §7.1 C):**

- Candidate **classes** are <ins>single-underlined</ins>.
- Candidate **operations** are <ins><ins>double-underlined()</ins></ins>, and always end with `()` so they stand out where a double underline can't be drawn (e.g. on GitHub).

Every underlined name matches a class or method in the code under the same name.

### 4.1 Scenario 1 — Book a flight

| | |
| --- | --- |
| **Actors** | Customer (primary). A Flight agent can run the same scenario on a customer's behalf. |
| **Preconditions** | The customer is logged in. The <ins>Flight</ins> is `SCHEDULED` and has not departed. |
| **Postconditions (success)** | <ins>Reservation</ins> `CONFIRMED` with a unique 6-character code and the amount paid. <ins>Payment</ins> `COMPLETED`, storing only the last 4 card digits. The <ins>Seat</ins> is taken. |
| **Postconditions (failure)** | Nothing is saved; the seat stays free. |

**Main flow**

1. The customer opens Search flights. The <ins>FlightSearchViewController</ins> builds a <ins>SearchCriteria</ins> and calls <ins><ins>searchFlights()</ins></ins> on the <ins>FlightSearchController</ins>. It returns a list of <ins>FlightSummary</ins> entries.
2. The customer selects a flight. The <ins>FlightDetailsViewController</ins> calls <ins><ins>getFlightDetails()</ins></ins>, which returns <ins>FlightDetails</ins>: the flight with each <ins>Seat</ins> and its <ins>SeatAvailability</ins>.
3. The customer picks a free seat and continues to payment.
4. The payment screen lists the customer's delivered offers eligible for the flight. The customer may select one and reviews the discounted total. The <ins>PaymentViewController</ins> builds a <ins>BookingRequest</ins> with <ins>PaymentDetails</ins> and the optional promotion id, then calls <ins><ins>book()</ins></ins> on the <ins>BookingController</ins>.
5. Inside one transaction (<ins>TransactionRunner</ins> <ins><ins>inTransaction()</ins></ins>), the BookingController checks the flight, seat and customer's other bookings. It uses the <ins>FlightRepository</ins>, <ins>SeatRepository</ins> and <ins>ReservationRepository</ins> (<ins><ins>hasConfirmedOnFlight()</ins></ins>). If an offer was selected, it asks the <ins>PromotionController</ins> for the <ins><ins>discountedFare()</ins></ins>, which checks that the <ins>Promotion</ins> was delivered to this customer this month and covers the route. The fare the screen showed must equal the fare computed here.
6. The <ins>PaymentController</ins> runs <ins><ins>processPayment()</ins></ins> with a <ins>CardPayment</ins>:
    - the card is checked with <ins><ins>validate()</ins></ins>;
    - a <ins>Payment</ins> is created with <ins><ins>initiate()</ins></ins>;
    - the issuer is asked to <ins><ins>authorize()</ins></ins>;
    - the payment is marked <ins><ins>complete()</ins></ins>.
7. The <ins>Reservation</ins> is created with <ins><ins>pending()</ins></ins>. The <ins>ConfirmationCodeGenerator</ins> picks the <ins><ins>next()</ins></ins> free code, and the reservation is set to <ins><ins>confirm()</ins></ins>.
8. The reservation is saved with <ins><ins>insert()</ins></ins>, and the PaymentController calls <ins><ins>recordPayment()</ins></ins>. The transaction commits.
9. The <ins>BookingConfirmationViewController</ins> shows the <ins>BookingConfirmation</ins>: the booking reference, seat, amount and card ending.

**Alternative flows**

- **A1. Invalid search criteria (step 1).** The control throws a <ins>ValidationException</ins>, and each error is shown under its field.
- **A2. Flight no longer available (steps 2, 5).** It departed or was archived after the search. A toast says so, and the user returns to the search.
- **A3. Seat just taken or not on this flight (step 5).** Someone booked the seat first, or the seat belongs to another flight. The transaction rolls back with a <ins>BookingException</ins> ("Seat 12A was just taken" or "That seat is not on this flight"), and the seat map reloads.
- **A4. Already booked (step 5).** The customer already has a seat on this flight. The booking is refused.
- **A5. Offer or fare changed (step 5).** The offer is no longer delivered, current or route-eligible ("That offer is no longer available for this flight."), or the fare changed ("The fare changed to $X. Review and try again."). The request is rejected and nothing is charged.
- **A6. Invalid card (step 6).** All invalid fields are reported at once and nothing is charged.
- **A7. Card declined (step 6).** The <ins>Payment</ins> calls <ins><ins>fail()</ins></ins>, and the transaction rolls back. The user sees "Your card was declined. No charge was made." and the CVV is cleared.
- **A8. Agent books for a customer.** The agent starts from the customer's profile (<ins>CustomerProfileViewController</ins>). The request carries the customer's id, and the BookingController checks that the agent may act for that customer.

### 4.2 Scenario 2 — Cancel a reservation

| | |
| --- | --- |
| **Actors** | Customer (primary); Flight agent on a customer's behalf. |
| **Preconditions** | The reservation is `CONFIRMED` and its flight hasn't departed. The actor is the reservation's customer, or an agent. |
| **Postconditions (success)** | <ins>Reservation</ins> `CANCELLED` with the cancellation time. <ins>Payment</ins> `REFUNDED` for the amount paid. The seat can be booked again. |

**Main flow**

1. The customer opens My trips (<ins>MyTripsViewController</ins>), which lists their trips through <ins><ins>listMyReservations()</ins></ins>. Each trip is a <ins>ReservationSummary</ins>, grouped in <ins>MyTrips</ins>.
2. The customer opens an upcoming trip. The <ins>TripDetailsViewController</ins> calls <ins><ins>getReservation()</ins></ins>, which returns the <ins>ReservationDetails</ins>.
3. The customer chooses Cancel trip. A <ins>ConfirmDialog</ins> states the exact refund and the card it goes to, and the customer confirms.
4. The <ins>BookingController</ins> runs <ins><ins>cancelReservation()</ins></ins> inside one transaction:
    - it loads the reservation with <ins><ins>findById()</ins></ins>;
    - it checks the effective status with <ins><ins>statusAt()</ins></ins>;
    - it moves the <ins>Reservation</ins> to cancelled with <ins><ins>cancel()</ins></ins>, and the <ins>ReservationRepository</ins> records it with <ins><ins>markCancelled()</ins></ins>.
5. The <ins>PaymentController</ins> runs <ins><ins>refund()</ins></ins>:
    - the <ins>Payment</ins> moves from COMPLETED to REFUNDED with <ins><ins>refund()</ins></ins>;
    - the <ins>PaymentRepository</ins> records it with <ins><ins>markRefunded()</ins></ins>.

    The transaction commits.

6. The screen shows "Trip cancelled. $329.00 refunded." and the Cancelled badge.

**Alternative flows**

- **A1. Already cancelled (step 4).** The trip was cancelled on another screen. A <ins>BookingException</ins> is shown and the trip reloads.
- **A2. Already departed (step 4).** <ins><ins>statusAt()</ins></ins> reports `COMPLETED`, so the trip can't be cancelled.
- **A3. Refund fails (step 5).** The whole transaction rolls back, so the trip stays confirmed and paid.
- **A4. Another customer's trip.** An <ins>AccessDeniedException</ins> is raised. An agent may cancel any customer's trip, from the customer's profile.

### 4.3 Scenario 3 — Remove an outdated flight

| | |
| --- | --- |
| **Actors** | System administrator. |
| **Preconditions** | The administrator is logged in. The <ins>Flight</ins> exists and is not already archived. |
| **Postconditions (upcoming flight)** | The <ins>Flight</ins> is archived; every confirmed <ins>Reservation</ins> is cancelled and its <ins>Payment</ins> refunded for the amount paid. |
| **Postconditions (departed flight)** | The <ins>Flight</ins> is archived. Existing trips and payments are unchanged. |
| **Postconditions (failure)** | The transaction rolls back; flight, reservations and payments keep their prior states. |

**Main flow**

1. The administrator opens Flights (<ins>ManageFlightsViewController</ins>) and chooses Remove on a flight.
2. The view calls <ins><ins>previewArchive()</ins></ins> on <ins>FlightManagementController</ins>. It checks the role and state, then returns an <ins>ArchiveImpact</ins> with the confirmed reservation count and refund total. Departed flights report zero cancellations and refunds.
3. A <ins>ConfirmDialog</ins> explains the impact. The administrator confirms.
4. The view calls <ins><ins>archiveFlight()</ins></ins>. In one <ins>TransactionRunner</ins> transaction, the control captures the departure state, gathers confirmed reservations for an upcoming flight, and archives the flight through <ins>FlightRepository</ins>.
5. For each upcoming confirmed reservation, the <ins>Reservation</ins> is set to <ins><ins>cancel()</ins></ins> and the <ins>ReservationRepository</ins> records it with <ins><ins>markCancelled()</ins></ins>. The <ins>PaymentController</ins> runs <ins><ins>refund()</ins></ins> on the <ins>Payment</ins> (COMPLETED → REFUNDED), the same path as a customer's cancellation. The refund is the reservation's amount paid.
6. The transaction commits and the view reloads the flight list with a success message and the number of refunds.

**Alternative flows**

- **A1. Flight does not exist.** <ins>FlightManagementController</ins> raises <ins>NotFoundException</ins>; the view shows an error.
- **A2. Flight is already archived.** The control raises <ins>BookingException</ins>; no writes occur.
- **A3. Flight has departed.** The flight is archived, but trip and payment history remains unchanged.
- **A4. No confirmed reservations.** The flight is archived without reservation or payment changes.
- **A5. A cancellation or refund write fails.** <ins>TransactionRunner</ins> rolls back the archive and every preceding update.
- **A6. Actor is not an administrator.** <ins>AccessDeniedException</ins> is raised before the archive operation.

---

## 5. Sequence diagrams

Sequences 1–4 are the four the spec asks for: flight search, booking and payment, removing an outdated flight, and monthly promotions. Sequences 5–7 add cancellation, login and flight creation. Each sequence is driven by a `<<control>>` class from the class diagram ([§7](#7-class-diagrams-and-design-patterns)), and its messages are real method names.

### 5.1 Sequence 1 — Search flights

![Sequence diagram: search flights](../diagrams/out/sequence-search-flights.svg)

`FlightSearchViewController` → `FlightSearchController.searchFlights`:

1. The role is checked.
2. Each airport is looked up (`AirportRepository.findByCode`), and so is the airline if one was chosen (`AirlineRepository.findByCode`). Every invalid field is reported together.
3. `FlightRepository.search` returns the scheduled flights, and departed ones are filtered out with `Flight.isDeparted`.

### 5.2 Sequence 2 — Book a flight with payment

![Sequence diagram: book a flight](../diagrams/out/sequence-book-flight.svg)

The whole booking runs inside `TransactionRunner.inTransaction`:

1. The checks run first. When the request names an offer, `BookingController` asks `PromotionController.discountedFare`, which refuses an offer not delivered to the customer this month, archived, or not covering the route. The fare is computed here, never taken from the screen (ADR-0024).
2. `PaymentController.processPayment` uses the `CardPayment` strategy and charges the recomputed amount. It drives `Payment` from INITIATED to AUTHORIZED to COMPLETED.
3. `Reservation` goes from PENDING to CONFIRMED.
4. Both rows are inserted.

A declined card makes `Payment.fail()` run and throws `BookingException`, which rolls everything back.

### 5.3 Sequence 3 — Remove an outdated flight

![Sequence diagram: remove an outdated flight](../diagrams/out/sequence-archive-flight.svg)

The administrator previews the impact before confirming. For an upcoming flight, archiving, the reservations' cancellation and the payments' refunds (`PaymentController.refund`) commit together. A departed flight is archived without changing existing trips or payments (ADR-0021).

### 5.4 Sequence 4 — Deliver and apply monthly promotions

![Sequence diagram: monthly promotions](../diagrams/out/sequence-monthly-promotions.svg)

`SceneRouter` checks customer logins through `PromotionController`. The controller selects up to three offers once per customer and month using `PromotionSelectionStrategy`, then records deliveries transactionally. A customer can revisit delivered offers, start a route-prefilled search from an offer, and select an eligible offer during booking, where `BookingController.book` gets the fare from `PromotionController.discountedFare` (Sequence 2).

### 5.5 Sequence 5 — Cancel a reservation with a full refund

![Sequence diagram: cancel a reservation](../diagrams/out/sequence-cancel-reservation.svg)

In one transaction, `BookingController.cancelReservation` moves the reservation to CANCELLED, and `PaymentController.refund` moves the payment to REFUNDED. The refund is the stored amount paid, never the flight's current price.

### 5.6 Sequence 6 — Log in

![Sequence diagram: log in](../diagrams/out/sequence-login.svg)

`AuthenticationController.login` loads the credentials. `UserFactory` builds the right `User` subclass from the `role` column; `PasswordHasher.verify` checks the PBKDF2 hash. For an unknown email a decoy hash is checked, so both failures take the same time. On success, `SceneRouter.startSession` builds the role sidebar and checks for customer promotions.

### 5.7 Sequence 7 — Add a flight with its seats

![Sequence diagram: add a flight](../diagrams/out/sequence-add-flight.svg)

1. `FlightFormViewController` turns the text it reads into values ("$199" into 19900 cents, "14:00" into a time) and reports unreadable text under its field without calling the control.
2. `FlightManagementController.createFlight` checks the role, looks up the route and aircraft, and validates every field: the number pattern and airline prefix, a future departure, arrival after it within 20 hours, and the price range.
3. Inside one `TransactionRunner` transaction it checks that the number doesn't already depart at that time and that the aircraft isn't flying another non-archived flight then (`FlightRepository.findOverlappingFlight`).
4. It inserts the flight, then `SeatRepository.insertForFlight` generates one seat per position of the aircraft's layout. If the seats can't be created, the flight is rolled back too.

---

## 6. State-transition diagrams

### 6.1 Overall system

![State diagram: FlyRes system](../diagrams/out/system-state.svg)

- **Starting:** create and seed the database on first run.
- **Logged out:** login and registration.
- **Authenticating.**
- **Logged in:** one sub-state per role.
    - A customer session starts with the monthly promotions check.
    - An agent session can enter and leave the "booking for a customer" mode.
    - An admin session manages flights, routes, aircraft and promotions.
    - Every role starts on its own Home dashboard and can open My account.
- **Exit.**

### 6.2 Payment

![State diagram: payment](../diagrams/out/payment-state.svg)

Matches `domain.booking.Payment` exactly:

- `initiate` → INITIATED.
- `authorize` → AUTHORIZED.
- `complete` → COMPLETED.
- `fail` from INITIATED or AUTHORIZED → FAILED.
- `refund` from COMPLETED → REFUNDED.

Any other call throws `IllegalStateException`, and `PaymentTest` covers both legal and illegal transitions. Only COMPLETED and REFUNDED payments are ever stored.

### 6.3 Reservation

![State diagram: reservation](../diagrams/out/reservation-state.svg)

Matches `domain.booking.Reservation` exactly:

- `pending` → PENDING (in memory only).
- `confirm` → CONFIRMED.
- `changeSeat` is a self-transition on CONFIRMED.
- `cancel` → CANCELLED.
- COMPLETED is **derived**, never stored: `statusAt(clock)` reports it once the flight has departed.

Illegal calls throw `IllegalStateException`, and `ReservationTest` covers them.

---

## 7. Class diagrams and design patterns

The class diagram is shown as five views, one per part of the design, so each stays readable on its page. Each view has attributes and operations, but not constructors, getters, exceptions, JavaFX types or collections as classes. When a view uses a class that another view details, it shows only the class name: diagram 2 draws it as a small box labelled "from diagram N", and diagram 3 uses it as a field type.

The complete, feature-maintained map of every class, including UI components and constructors, is `docs/diagrams/class-diagram.puml`.

### 7.1 Users and the flight network

![Class diagram 1: users and the flight network](../diagrams/out/class-design-users-flights.svg)

The `User` hierarchy is built by the **Factory** `UserFactory` from the single `users` table. A `Flight` flies one `Route` with one `Aircraft` and owns one `Seat` per position of the aircraft's layout.

### 7.2 Bookings, payments and promotions

![Class diagram 2: bookings, payments and promotions](../diagrams/out/class-design-booking.svg)

`Reservation` and `Payment` follow the **State** pattern ([§6](#6-state-transition-diagrams)). A reservation keeps the amount paid, which a monthly offer may have lowered (ADR-0024).

### 7.3 Facade, controls and strategies

![Class diagram 3: facade, controls and strategies](../diagrams/out/class-design-controls.svg)

Each control's fields are the collaborators `FlyResBackend` passes to its constructor; the repository types are detailed in diagram 4. Arrows show where one control uses another (booking uses payments and promotions; archiving a flight refunds through `PaymentController`) and the two **Strategy** patterns. Every control method that a role restricts first calls `Access.require(actor, action, roles…)`, which throws `AccessDeniedException`.

### 7.4 Repositories and data access

![Class diagram 4: repositories and data access](../diagrams/out/class-design-data.svg)

The **Repository** pattern: one interface per aggregate, realised by one `Sqlite…Repository` each, all sharing the **Singleton** `DatabaseManager` connection. `TransactionRunner` wraps multi-step writes.

### 7.5 Boundaries

![Class diagram 5: boundaries](../diagrams/out/class-design-boundary.svg)

Boundaries are grouped by feature package, and each arrow means "calls this control". The exact control method behind every screen is listed in the traceability table ([§9](#9-traceability)).

### 7.6 Design patterns

| Pattern | Where | Why |
| --- | --- | --- |
| **Facade** | `FlyResBackend` | The UI's single entry point. It wires the SQLite repositories into the controls with plain constructors, so the presentation layer never sees the data layer. |
| **Singleton** | `DatabaseManager.getInstance()` | One connection to the application database, with `PRAGMA foreign_keys = ON`. Tests use fresh in-memory databases (`forTesting()`). |
| **Repository / DAO** | `repository.*Repository` interfaces, realised by `data.sqlite.Sqlite*Repository` | Controls depend on interfaces only (rule 3), and all SQL lives in one package (rule 5). |
| **Factory** | `UserFactory.create(role, …)` | Builds a `Customer`, `FlightAgent` or `Administrator` from the `role` column of the single `users` table. |
| **Strategy** | `PaymentMethod` ← `CardPayment`; `PromotionSelectionStrategy` ← `RandomPromotionSelector` | Payment methods and promotion selection are swappable; promotion selection is testable with a seeded `Random`. |
| **State** | `Reservation`, `Payment` | Each status change is a method that checks the current state, so illegal transitions are impossible ([§6](#6-state-transition-diagrams)). |
| **Unit of work** | `TransactionRunner.inTransaction` | Every multi-step write (booking, cancel, change seat, archive flight, promotion delivery) commits or rolls back as a whole. |

---

## 8. Package diagram

![Package diagram](../diagrams/out/package-diagram.svg)

Every class is public unless marked `<<package-private>>`. Only three are: `Access`, `ConfirmationCodeGenerator` and `CustomerFields`, all in `control`.

The arrows show the main dependencies that `ArchitectureTest` (ArchUnit) allows; a note lists the rest, which nearly every package has, so the diagram stays readable. The build fails if code breaks these rules:

| Rule | Statement |
| --- | --- |
| 1 | `ui.*` depends only on `FlyResBackend`, `control`, `domain` and `common.exception`. Never on `repository`, `data`, `data.sqlite`, `common.security` or `common.validation`. |
| 2 | Only the presentation layer uses JavaFX or AtlantaFX. |
| 3 | `control` depends on repository **interfaces**, never on `data.sqlite`. It may use `data.TransactionRunner`. |
| 4 | `domain` depends only on `domain`, `common` and the JDK. |
| 5 | JDBC, and so SQL, appears only in `data` and `data.sqlite` (plus `resources/db/*.sql`). |
| Naming | A UI class ending in `Controller` must end in `ViewController`. A `*Controller` outside the UI must be in `com.flyres.control`. |

---

## 9. Traceability

Each row follows one use case from the screen to the data.

| Use case | Boundary (`ui.view.*`) | Control method | Entities | Diagrams | ADR |
| --- | --- | --- | --- | --- | --- |
| Log in | `LoginViewController` | `AuthenticationController.login` | `User` (`Customer`, `FlightAgent`, `Administrator`), `UserFactory` | Activity 1, Sequence 6, System state | [0002](../adr/0002-authentication.md) |
| Log out | `SceneRouter` (sidebar) | `SceneRouter.logout` (UI only) | — | System state | [0002](../adr/0002-authentication.md) |
| Register | `RegisterViewController` | `AuthenticationController.registerCustomer` | `Customer` | Activity 1 | [0002](../adr/0002-authentication.md) |
| Search flights | `FlightSearchViewController` | `FlightSearchController.searchFlights` | `Flight`, `Route`, `Airport`, `Airline`, `FlightSummary`, `SearchCriteria` | Activity 2, Sequence 1 | [0004](../adr/0004-flight-search.md) |
| View flight details | `FlightDetailsViewController` | `FlightSearchController.getFlightDetails` | `Flight`, `Seat`, `SeatAvailability`, `FlightDetails` | Activity 2 | [0005](../adr/0005-flight-details-and-seat-map.md) |
| Make a payment | `PaymentViewController` | `PaymentController.processPayment`, `recordPayment` | `Payment`, `PaymentDetails`; `CardPayment` | Activity 4, Sequence 2, Payment state | [0006](../adr/0006-simulated-card-payment.md) |
| Book a flight | `PaymentViewController`, `BookingConfirmationViewController` | `BookingController.book` | `Reservation`, `Payment`, `BookingRequest`, `BookingConfirmation` | Activity 3, Sequence 2, Reservation state | [0007](../adr/0007-booking-and-confirmation.md) |
| View booking history | `MyTripsViewController`, `TripDetailsViewController` | `BookingController.listMyReservations`, `getReservation` | `MyTrips`, `ReservationSummary`, `ReservationDetails` | — | [0008](../adr/0008-my-trips.md) |
| Cancel a reservation | `TripDetailsViewController`, `CustomerProfileViewController` | `BookingController.cancelReservation` → `PaymentController.refund` | `Reservation`, `Payment` | Sequence 5, Reservation and Payment state | [0009](../adr/0009-cancel-reservation.md) |
| Modify a reservation | `ChangeSeatViewController` | `BookingController.changeSeat` | `Reservation`, `Seat` | Reservation state | [0010](../adr/0010-change-seat.md) |
| View customer details | `CustomerListViewController`, `CustomerProfileViewController` | `CustomerManagementController.searchCustomers`, `getCustomerProfile` | `Customer`, `CustomerProfile`, `PaymentRecord` | — | [0011](../adr/0011-agent-customer-profiles.md) |
| Create customer profile | `CustomerFormViewController` | `CustomerManagementController.createCustomer` | `Customer` (`CreatedCustomer`, `NewCustomerRequest`) | — | [0012](../adr/0012-agent-create-customer.md) |
| Edit customer details | `CustomerFormViewController` | `CustomerManagementController.updateCustomer` | `Customer` (`CustomerUpdate`) | — | [0013](../adr/0013-agent-edit-customer.md) |
| Book, view, cancel and modify trips for a customer | `CustomerProfileViewController`, `PaymentViewController` | `BookingController.book`, `cancelReservation`, `changeSeat`, `listReservationsForCustomer` | `Reservation`, `Payment`, `Customer` | System state (agent sub-state) | [0014](../adr/0014-agent-acts-for-customer.md) |
| View schedules and passenger list | `ScheduleViewController` | `FlightSearchController.getSchedule`; `BookingController.listPassengers` | `FlightSummary`, `ScheduleQuery`, `PassengerEntry` | — | [0015](../adr/0015-flight-schedule.md) |
| Manage aircraft | `AircraftViewController` | `FlightManagementController.listAircraft`, `listAirlines`, `addAircraft`, `updateAircraft` | `Aircraft`, `Airline` (`AircraftRequest`, `AircraftOverview`) | — | [0016](../adr/0016-admin-manage-aircraft.md) |
| Manage routes | `RoutesViewController` | `FlightManagementController.listRoutes`, `listAirports`, `addRoute` | `Route`, `Airport` (`RouteOverview`) | — | [0017](../adr/0017-admin-manage-routes.md) |
| Add flight, Update flight details | `ManageFlightsViewController`, `FlightFormViewController` | `FlightManagementController.listFlights`, `createFlight`, `updateFlight` | `Flight`, `Seat`, `Route`, `Aircraft` (`FlightRequest`, `FlightUpdate`, `FlightSummary`) | Sequence 7 | [0018](../adr/0018-admin-manage-flights.md) |
| Manage my account | `AccountViewController` | `AuthenticationController.changePassword`; `CustomerManagementController.updateOwnProfile` | `User`, `Customer` | System state | [0019](../adr/0019-my-account.md) |
| Remove outdated flight | `ManageFlightsViewController` | `FlightManagementController.previewArchive`, `archiveFlight` | `Flight`, `ArchiveImpact`, `Reservation`, `Payment` | Scenario 3, Sequence 3 | [0021](../adr/0021-remove-flights-with-archive-refunds.md) |
| Manage promotions | `PromotionsViewController` | `PromotionController.listPromotions`, `createPromotion`, `updatePromotion`, `archivePromotion` | `Promotion`, `PromotionRequest`, `PromotionOverview` | — | [0022](../adr/0022-admin-manage-promotions.md) |
| Receive monthly promotions | `SceneRouter`, `OffersViewController` | `PromotionController.getPromotionsForLogin`, `listMyPromotions` | `Promotion`, `PromotionDelivery` | Sequence 4, System state | [0023](../adr/0023-monthly-promotions-on-customer-login.md) |
| Apply a monthly offer | `PaymentViewController`, `OffersViewController` | `PromotionController.listApplicablePromotions`; `BookingController.book` → `PromotionController.discountedFare` | `Promotion`, `BookingRequest`, `Reservation`, `Payment` | Activity 3, Sequences 2 and 4 | [0024](../adr/0024-promotion-discounts-at-payment.md) |
| See my Home dashboard | `HomeViewController` | Customer: `BookingController.listMyReservations`, `PromotionController.listMyPromotions`; Agent: `FlightSearchController.getSchedule`; Admin: `FlightManagementController.listFlights`, `PromotionController.listPromotions` | `Reservation`, `Promotion`, `FlightSummary` | Activity 1, System state | [0026](../adr/0026-role-based-home-dashboards.md) |

---

## 10. Non-functional requirements

| Quality | How the design meets it |
| --- | --- |
| **Usability** | One window. Each role lands on a Home dashboard with its most useful information and next actions, and the sidebar shows only the screens for that role. Validation errors appear under the field they concern. Success is shown with a short toast. Every destructive action (cancel, archive) asks for confirmation and says exactly what will happen, e.g. "$329.00 will be refunded in full to the card ending 4242." Empty lists show an explanation instead of a blank table. One calm theme (AtlantaFX Primer Light) with an 8 px spacing scale. |
| **Portability** | Java 21 and JavaFX 21. The embedded SQLite database is created on first launch in the user's home folder, with no server or installation, so the JAR runs from any directory. A runnable `FlyRes.jar` is built with `./gradlew :frontend:shadowJar`, and `./gradlew packageSubmission` bundles it with the source ZIP; the target machine needs JDK 21. The JAR carries the JavaFX libraries of the OS it was built on, so it is built once per platform (ADR-0025). |
| **Maintainability** | <ul><li>Three layers with BCE stereotypes, whose dependency rules are enforced on every build (`ArchitectureTest`).</li><li>The facade keeps the UI independent of the data layer.</li><li>Repository interfaces let controls be tested against an in-memory database.</li><li>One control class per major use case, so a feature has one obvious home.</li><li>Every feature has an ADR recording its decisions ([§11](#11-design-rationale-architecture-decision-records)).</li></ul> |
| **Reliability** | <ul><li>Every multi-step write is one transaction (`TransactionRunner`), so a declined card, failed refund, or failed promotion delivery leaves no partial data.</li><li>A partial unique index on `reservations(seat_id) WHERE status = 'CONFIRMED'` makes a double booking impossible even if two bookings race.</li><li>Foreign keys are on for every connection.</li><li>State transitions are guarded by the State pattern.</li><li>Unexpected errors are caught and shown in a dialog instead of crashing (ADR-0003).</li><li>531 automated tests (JUnit 5) cover every control method's success and failure paths, the state machines, the repositories, the schema and its upgrade step.</li></ul> |
| **Security** | <ul><li>Passwords: PBKDF2-HMAC-SHA512 with a per-user salt and 210,000 iterations.</li><li>The same login failure message for unknown email and wrong password, with equal timing.</li><li>Only the last 4 card digits are stored; the full number and CVV are never stored or logged.</li><li>Role checks in every control method (the UI hiding a button is only cosmetic).</li><li>Prepared statements only, never SQL built from strings.</li><li>Discounts are recomputed by the backend from the customer's delivered offers; the client cannot submit an arbitrary discount amount.</li></ul> |
| **Scalability** | The system is single-user by design (spec). Still, the layering allows growth without changing the business rules: the data layer could move to a server database by adding new `repository` implementations, and new payment methods or promotion strategies plug in as strategies. Searches run as single indexed SQL queries rather than loading all flights. |
| **Testability** | `Clock` and `Random` are injected into anything that reads "now" or draws randomly, so tests are deterministic. Each test gets a fresh in-memory database (`DatabaseManager.forTesting()`). |

---

## 11. Design rationale: Architecture Decision Records

Each feature is documented by an ADR in `docs/adr/`, written when the feature is built. It covers the context, the design and every non-obvious decision with the options considered. This document refers to them instead of repeating them.

| ADR | Decision |
| --- | --- |
| [0001](../adr/0001-record-architecture-decisions.md) | Record architecture decisions |
| [0002](../adr/0002-authentication.md) | Authentication: login, customer registration, logout |
| [0003](../adr/0003-unexpected-error-handling.md) | Unexpected error handling |
| [0004](../adr/0004-flight-search.md) | Flight search |
| [0005](../adr/0005-flight-details-and-seat-map.md) | Flight details and seat map |
| [0006](../adr/0006-simulated-card-payment.md) | Simulated card payment |
| [0007](../adr/0007-booking-and-confirmation.md) | Booking and confirmation |
| [0008](../adr/0008-my-trips.md) | My trips |
| [0009](../adr/0009-cancel-reservation.md) | Cancel a reservation with a full refund |
| [0010](../adr/0010-change-seat.md) | Modify a reservation: change seat |
| [0011](../adr/0011-agent-customer-profiles.md) | Agent: find customers and view their profiles |
| [0012](../adr/0012-agent-create-customer.md) | Agent: create a customer profile with a temporary password |
| [0013](../adr/0013-agent-edit-customer.md) | Agent: edit customer details |
| [0014](../adr/0014-agent-acts-for-customer.md) | Agent: book, cancel and change seats on behalf of a customer |
| [0015](../adr/0015-flight-schedule.md) | Flight schedule and passenger lists |
| [0016](../adr/0016-admin-manage-aircraft.md) | Admin: manage aircraft |
| [0017](../adr/0017-admin-manage-routes.md) | Admin: manage routes |
| [0018](../adr/0018-admin-manage-flights.md) | Admin: add flights and update flight details |
| [0019](../adr/0019-my-account.md) | My account: change password and edit own profile |
| [0020](../adr/0020-hide-components-in-release.md) | Hide the developer Components screen in the release JAR |
| [0021](../adr/0021-remove-flights-with-archive-refunds.md) | Remove flights with archive and refunds |
| [0022](../adr/0022-admin-manage-promotions.md) | Admin: create, schedule and archive promotions |
| [0023](../adr/0023-monthly-promotions-on-customer-login.md) | Monthly promotions on customer login |
| [0024](../adr/0024-promotion-discounts-at-payment.md) | Promotion discounts at payment |
| [0025](../adr/0025-release-submission-package.md) | Build a platform-specific release submission package |
| [0026](../adr/0026-role-based-home-dashboards.md) | Role-based Home dashboards |

---

## 12. Appendix: database schema

![Entity-relationship diagram](../diagrams/out/er-diagram.svg)

The schema is in `backend/src/main/resources/db/schema.sql`. Money is stored as integer cents and times as ISO-8601 text. Promotion rules store a percentage discount and optional origin/destination airport codes; a route restriction matches both directions.
