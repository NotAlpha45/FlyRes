# ADR-0026: Role-based Home dashboards

- **Status:** Accepted
- **Date:** 2026-12-02
- **Issue:** FLY-25 (#27)
- **Control(s):** none new; reads `BookingController`, `PromotionController`, `FlightSearchController`, `FlightManagementController`

## Context

Home was a placeholder. After login, each role should land on something useful: a customer on their next trip, an agent on today's departures and a customer search, an administrator on the numbers that need attention. The issue allows no new control class and only read methods.

## Decision

- **One screen, three sections.** `HomeView.fxml` holds a customer, an agent and an administrator section, and `HomeViewController` shows and fills only the signed-in role's section. The other sections stay hidden and are never loaded, so no role triggers another role's control call.
- **Only existing control reads, no new methods.**
  - Customer: `BookingController.listMyReservations` gives the next trip (the first of `MyTrips.upcoming`, which is sorted soonest first) and the upcoming count. `PromotionController.listMyPromotions` gives "Offers this month".
  - Agent: `FlightSearchController.getSchedule(today, today)` gives "Departing today" with its load column. It never returns departed flights, so the list empties as the evening goes on. A search box opens Customers with the query run (`CustomerListViewController.restoreSearch`).
  - Administrator: `FlightManagementController.listFlights` with the `SCHEDULED` filter gives "departing today" and "next 30 days". `PromotionController.listPromotions` gives this month's and next month's promotions, counting only scheduled ones. Quick actions open New flight and New promotion (`PromotionsViewController.startNewPromotion`).
- **The view only counts and formats.** These lists are small (one user's trips, one day's or month's flights), so dedicated count queries are not worth new control methods.
- **Always fresh.** The router rebuilds a screen each time it is opened, so returning Home after a booking or cancellation shows the new numbers.
- **Offers are delivered before Home loads.** `SceneRouter.startSession` now calls `getPromotionsForLogin` first, then opens Home, then shows the offers dialog. Otherwise a customer's first login of the month would show "Offers this month: 0" behind the dialog.
- **Demo data.** The seed adds WS3299, which leaves three hours after the database is created, so "Departing today" has a row on a fresh database. If the database is created after 21:00, that flight departs the next day and the list is empty, which is the correct behaviour.

## Options considered

| Option | Why not |
| --- | --- |
| Three FXML files picked by role | Three small files and a loader branch for no real gain; one file keeps the screen easy to read |
| New count methods (for example `countUpcomingFlights`) | The existing lists are small; more control methods would mean more surface to test and document for the same numbers |
| Charts | Out of scope in the issue |

## Consequences

- Each role's Home makes only that role's calls, which the controls' role checks already allow.
- Adding a card later means one more read in the matching section; if a list ever grows large, a count method can be added to the right control then.
