# ADR-0022: Admin — create, schedule and archive promotions

- **Status:** Accepted
- **Date:** 2026-11-30
- **Issue:** FLY-21 (#23)
- **Control:** `PromotionController`

## Context

Administrators need to prepare monthly promotional news. Promotions can be scheduled for the current or a future month, changed only before delivery, and archived without deleting the record or its delivery history. FLY-22 will select and deliver offers to customers.

## Decision

- Represent promotion content and target month as immutable details; only the stored lifecycle status changes from `SCHEDULED` to `ARCHIVED`.
- Store a promotion's target month as `yyyy-MM`, matching the existing schema and `YearMonth` domain type.
- Keep `PromotionDelivery` rows as history. Their count locks a promotion against edits; archiving does not remove them.
- Validate title, description and target month in `PromotionController`. The control is the source of truth for the 80/500 character limits and the current-month boundary.
- Run create, edit and archive writes through `TransactionRunner`.
- Keep the management screen in one admin sidebar view. Its table can filter all promotions by month; the form offers the current month and the next 12 months.
- Editing is disabled in the UI for archived or delivered promotions, and the control independently rejects those edits.

## Consequences

- Customers whose offer set was already recorded will not receive a promotion added later for that same month.
- Archived promotions remain available for administrative history and are hidden from customer delivery by FLY-22.
- Delivery selection and login-time offers remain outside this feature.
