# ADR-0021: Remove flights with archive and refunds

- **Status:** Accepted
- **Date:** 2026-11-30
- **Issue:** FLY-20
- **Control(s):** `FlightManagementController`

## Context

FLY-20 lets an administrator remove a flight without deleting its database row. Removing a flight must archive it and, for an upcoming flight, cancel every confirmed reservation and refund every completed payment in one transaction.

## Decision

- `Flight.archive()` changes `SCHEDULED` to `ARCHIVED` and rejects a second archive.
- `previewArchive` reports the confirmed-reservation count and the sum of reservation amounts for upcoming flights.
- `archiveFlight` runs in `TransactionRunner`: archive the flight, cancel and refund only confirmed reservations for upcoming flights, and commit only if every step succeeds.
- Each refund goes through `PaymentController.refund`, the same path `BookingController.cancelReservation` uses, so the payment's `COMPLETED → REFUNDED` transition is checked by the `Payment` state rather than written straight to the table.
- Already-cancelled reservations and their refunded payments are skipped.
- A departed flight is archived but its confirmed reservations and completed payments remain unchanged, because those trips have already occurred. This answers the open question in FLY-20 and was confirmed by the team.
- If any cancellation or refund operation fails, the transaction rolls back the flight, reservation and payment changes.

## UI

The Manage Flights table provides a Remove action for scheduled and departed flights. It opens `ConfirmDialog` with passenger/refund impact or the departed-flight rule, refreshes the table after success, and shows the result as a toast.

## Consequences

- Archived flights disappear from customer search and future schedules.
- Existing reservation and payment rows are retained.
- The flight's status and effective trip status remain traceable through the existing state patterns.
