# ADR-0023: Monthly promotions on customer login

- **Status:** Accepted
- **Date:** 2026-11-30
- **Issue:** FLY-22 (#24)
- **Control:** `PromotionController`

## Context

The specification says a promotion is selected when the application is first opened in a month. The project's agreed design, already used in the system requirements, is to select up to three promotions for each customer on their first login of the month. Staff do not receive offers. Customers can revisit their delivered offers for the current month.

## Decision

- Follow the per-customer, first-login rule and document it as the intended interpretation of the specification wording.
- Select up to three distinct scheduled promotions for the current `YearMonth`, using a `PromotionSelectionStrategy` injected into `PromotionController`. Production wiring uses `RandomPromotionSelector` with `SecureRandom`; tests can provide a seeded `Random`.
- Record each selected promotion as a `PromotionDelivery` in the same transaction that checks whether the customer already has a delivery set for that month.
- If no scheduled promotions exist, return an empty list and write no delivery rows. This lets a later login deliver offers added during the month.
- Once any delivery exists for the customer and month, that set is final. Subsequent login checks return no modal offers; the Offers screen lists the delivered promotions that remain scheduled.
- Archive preserves delivery history while hiding the promotion from the customer's Offers screen.
- Trigger delivery from `SceneRouter.startSession` only for a customer. The Offers screen and dialog display the results through JavaFX boundary classes.

## Consequences

- Two customers may receive different random sets, while each customer's set remains stable for the month.
- A month with one or two scheduled promotions delivers all of them. A month with no offers records nothing.
- Customers can reopen the Offers screen to read their current month's delivered offers; agents and admins have no Offers navigation entry.
