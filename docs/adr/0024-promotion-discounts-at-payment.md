# ADR-0024: Promotion discounts at payment

- **Status:** Accepted
- **Date:** 2026-12-02
- **Issue:** FLY-22 (#24), extending FLY-21 (#23)
- **Control(s):** `PromotionController`, `BookingController`

## Context

FLY-21 and FLY-22 treated promotions as news only and listed "applying discounts at booking" as out of scope. PR #56 added discounts anyway, and the team decided to keep them: a promotion such as "Save 15% on Calgary–Vancouver" means more if the fare actually drops. This changes a settled booking rule, because until now a customer always paid the flight's price.

## Decision

- **A promotion can carry a discount.** `discount_percent` is 0–90; 0 means news only. An optional airport pair limits it to one route, in either direction. With a discount and no airports, it applies to any flight. Airport codes must be seeded airports and must differ.
- **Only offers the customer received this month apply.** `PromotionController.listApplicablePromotions` returns the customer's delivered, still-scheduled discounts that cover the flight's route, largest first. An agent booking for a customer sees that customer's offers.
- **An offer can be used for any number of bookings in its month.** The month is the delivery month; next month's set replaces it.
- **The control recomputes the fare.** `BookingRequest` carries the chosen `promotionId`. Inside the booking transaction, `BookingController` asks `PromotionController.discountedFare`, which refuses an offer that wasn't delivered, was archived or doesn't cover the route. The price check then compares the discounted fare with the one the screen showed.
- **`BookingController` depends on `PromotionController`, not on `PromotionRepository`.** This matches how it already uses `PaymentController`, and keeps the offer rule in one place. No new control class is added.
- **Rounding:** the discount rounds the fare down to the cent and never goes below one cent.
- **The reservation and payment store what was paid.** A cancellation refunds that amount, so the existing refund rule ("full refund of the amount paid") is unchanged.
- **Existing databases are upgraded in place.** `DatabaseManager` adds the three columns when they are missing. This is the project's first upgrade step; it only adds columns, is safe to run on every launch, and is covered by `DatabaseManagerTest`. A reset (`rm -rf ~/.flyres`) still works and remains the normal path for larger schema changes.

## Options considered

| Option | Why not |
| --- | --- |
| Keep promotions as news only | The team wanted promotions to have an effect on the booking |
| A separate discount-code entity | More schema and screens for the same result; a promotion already has a month, a status and a delivery record |
| Let the payment screen send the final amount | The UI could charge any amount; the control must compute it |
| Require a database reset instead of an upgrade | Testers with an existing database would see a crash on the new columns |

## Consequences

- `Reservation.amountCents` can now be less than the flight's price. Every screen already shows the stored amount, not the current price.
- Admins see each promotion's rule in the Promotions table ("15% off YYC ↔ YVR" or "News").
- The design document's booking sequence and business rules need the offer step; this is done in the docs-branch sync.
- Supersedes the "promotions are news only" scope note in FLY-21 and FLY-22. ADR-0022 and ADR-0023 still hold for management and delivery.
