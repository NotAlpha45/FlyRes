# Architecture Decision Records

This folder is FlyRes's design log. Each record (ADR) explains **what a feature does, how it is built across the BCE layers, and why** we chose that design over the alternatives. Together with the UML in [`../diagrams/`](../diagrams/), the ADRs are the documentation for the design report: the diagrams show the structure, and the ADRs give the reasons for it.

## When to write one

- **Every feature issue (`FLY-nn`) gets an ADR** in the same PR as its code. It documents the feature and every non-obvious decision made while building it.
- A cross-cutting decision that isn't tied to one feature (a new pattern, a convention change, a dependency) gets its own ADR.
- An accepted ADR is not rewritten later. If a decision changes, write a new ADR that **supersedes** the old one, and set the old one's status to `Superseded by ADR-NNNN`.

## How to write one

1. Copy [`0000-template.md`](0000-template.md) to `NNNN-short-title.md`, using the next free number.
2. Fill it in on the feature branch while you build. The *Decisions* section matters most: for each decision, list the options you considered and why you picked one.
3. Add a row to the index below.
4. Mention the ADR in the PR description.

## Index

| ADR | Title | Issue | Status |
| --- | --- | --- | --- |
| [0001](0001-record-architecture-decisions.md) | Record architecture decisions | — | Accepted |
| [0002](0002-authentication.md) | Authentication: login, customer registration, logout | FLY-04 | Accepted |
| [0003](0003-unexpected-error-handling.md) | Handling unexpected errors | FLY-28 | Accepted |
| [0004](0004-flight-search.md) | Flight search | FLY-05 | Accepted |
| [0005](0005-flight-details-and-seat-map.md) | Flight details and seat map | FLY-06 | Accepted |
| [0006](0006-simulated-card-payment.md) | Simulated card payment | FLY-07 | Accepted |
| [0007](0007-booking-and-confirmation.md) | Booking and confirmation | FLY-08 | Accepted |
| [0008](0008-my-trips.md) | My trips: reservations and booking history | FLY-09 | Accepted |
| [0009](0009-cancel-reservation.md) | Cancel a reservation with a full refund | FLY-10 | Accepted |
| [0010](0010-change-seat.md) | Modify a reservation: change seat | FLY-11 | Accepted |
| [0011](0011-agent-customer-profiles.md) | Agent: find customers and view their profiles | FLY-12 | Accepted |
| [0012](0012-agent-create-customer.md) | Agent: create a customer profile with a temporary password | FLY-13 | Accepted |
| [0013](0013-agent-edit-customer.md) | Agent: edit customer details | FLY-14 | Accepted |
| [0014](0014-agent-acts-for-customer.md) | Agent: book, cancel and change seats on behalf of a customer | FLY-15 | Accepted |
| [0015](0015-flight-schedule.md) | Flight schedule and passenger lists | FLY-16 | Accepted |
| [0016](0016-admin-manage-aircraft.md) | Admin: manage aircraft | FLY-17 | Accepted |
| [0017](0017-admin-manage-routes.md) | Admin: manage routes | FLY-18 | Accepted |
| [0018](0018-admin-manage-flights.md) | Admin: add flights and update flight details | FLY-19 | Accepted |
| [0019](0019-my-account.md) | My account: change password and edit own profile | FLY-26 | Accepted |
| [0020](0020-hide-components-in-release.md) | Hide the developer Components screen in the release JAR | FLY-27 | Accepted |
| [0021](0021-remove-flights-with-archive-refunds.md) | Remove flights with archive and refunds | FLY-20 | Accepted |
| [0022](0022-admin-manage-promotions.md) | Admin: create, schedule and archive promotions | FLY-21 | Accepted |
| [0023](0023-monthly-promotions-on-customer-login.md) | Monthly promotions on customer login | FLY-22 | Accepted |
| [0024](0024-promotion-discounts-at-payment.md) | Promotion discounts at payment | FLY-22 | Accepted |
| [0025](0025-release-submission-package.md) | Build a platform-specific release submission package | FLY-24 | Accepted |
| [0026](0026-role-based-home-dashboards.md) | Role-based Home dashboards | FLY-25 | Accepted |
