# FlyRes

FlyRes is a desktop flight reservation system built for the ENSF 614 term project at the University of Calgary. It is a single-user app with three roles (customer, flight agent and administrator) and runs on Java 21, JavaFX 21 and an embedded SQLite database.

This README is the developer guide. It covers how to run, develop, build and test the system.

---

## Prerequisites

| Tool | Version | Notes |
| --- | --- | --- |
| JDK | 17 or newer, to start Gradle | Gradle downloads **JDK 21** automatically on the first build (Foojay toolchain resolver). You don't need to install it. |
| Git | any recent version | |
| Gradle | **don't install it** | Always use the wrapper (`./gradlew`) that is checked into the repo. |

You don't need to install JavaFX or SQLite either. Gradle fetches both.

> **Windows:** use `.\gradlew.bat` in PowerShell or `cmd`, or `./gradlew` in Git Bash. The examples below use `./gradlew`.

---

## Quick start

```bash
git clone <repo-url> FlyRes
cd FlyRes
./gradlew run
```

The first run downloads Gradle, JDK 21 and the dependencies, so it takes a few minutes. Later runs are fast.

On first launch the app creates its database at `~/.flyres/flyres.db` (on Windows, `C:\Users\<you>\.flyres\flyres.db`). It builds the database from `schema.sql` and fills it from `seed.sql`.

## User guide

### Run the packaged app

Install JDK 21, download and extract `FlyRes-submission.zip`, then run the included JAR from a terminal:

```bash
java -jar FlyRes.jar
```

The JAR includes JavaFX libraries for the operating system where it was built. Build a separate JAR on Windows and macOS when distributing to both platforms:

```bash
./gradlew :frontend:shadowJar
```

The output is `frontend/build/libs/FlyRes.jar`. You can run it from any working directory. FlyRes stores its database and user data under your home directory, not beside the JAR. The first launch creates `~/.flyres/flyres.db` (Windows: `%USERPROFILE%\.flyres\flyres.db`) and seeds demo accounts and flights. Seed flight dates are relative to that first launch date.

To reset the demo and reseed it, close FlyRes and delete the `.flyres` folder from your home directory using the commands in [Resetting the database](#resetting-the-database). This permanently deletes local bookings and other app data.

You can run two instances at once; they use the same SQLite database. SQLite coordinates writes between them. If another instance holds a write lock longer than three seconds, the app reports that the last action was not saved. Wait for or close the other instance, then retry. The database remains protected by SQLite transactions.

### Demo accounts and roles

Use these accounts on a fresh database:

| Role | Email | Password | Main tasks |
| --- | --- | --- | --- |
| Customer | `maya@example.com` | `Customer#2026` | View offers, search and book flights, manage trips, change seats, cancel reservations, edit own profile. |
| Customer | `omar@example.com` | `Customer#2026` | Same customer tasks; useful for testing separate customer data. |
| Flight agent | `agent@flyres.ca` | `Agent#2026` | Create and edit customer profiles, book for a selected customer, view schedules and passenger lists. |
| Administrator | `admin@flyres.ca` | `Admin#2026` | Manage aircraft, routes, flights and promotions; edit flight prices and remove flights. |

Payments are simulated. Use any future expiry month/year and any three-digit security code:

| Card number | Result |
| --- | --- |
| `4242 4242 4242 4242` | Approved. |
| `4000 0000 0000 0002` | Declined; any valid card number ending in `0002` also declines. |
| `4242 4242 4242 4241` | Rejected inline because it fails the Luhn check. |

The app stores only the cardholder name and last four digits. Never use a real payment card in this demo.

For a guided walkthrough of each role, see [docs/demo-script.md](docs/demo-script.md).

---

## Commands

| Command | What it does |
| --- | --- |
| `./gradlew build` | Compiles everything and runs all tests, including `ArchitectureTest`. **It must pass before you open a PR.** |
| `./gradlew run` | Launches the app. |
| `./gradlew test` | Runs all tests. |
| `./gradlew :backend:test --tests "com.flyres.data.DatabaseManagerTest"` | Runs one test class. |
| `./gradlew :frontend:shadowJar` | Builds a runnable fat JAR at `frontend/build/libs/FlyRes.jar`. Run it with `java -jar` on JDK 21. |
| `./gradlew packageSource` | Zips every `.java` file into `build/distributions/FlyRes-source.zip` (a submission requirement). |
| `./gradlew packageSubmission` | Builds `build/distributions/FlyRes-submission.zip` with the platform-specific JAR (`FlyRes.jar`) and a ZIP of all Java sources (`FlyRes-source.zip`), as spec §7.2 asks. Submit the design PDF (`docs/design/FlyRes-Design-Document.pdf`) separately. |
| `./gradlew clean` | Deletes all build output. |

### Resetting the database

There are no migrations. After any change to `schema.sql` or `seed.sql`, delete the database. The next launch recreates and reseeds it.

```bash
rm -rf ~/.flyres                            # macOS / Linux / Git Bash
Remove-Item -Recurse -Force $HOME\.flyres   # PowerShell
```

---

## Project structure

The project has two Gradle modules. The backend has **no JavaFX dependency**.

```
backend/                       business and data layers
  com.flyres.FlyResBackend     facade: wires repositories into controls; the UI's only entry point
  com.flyres.domain.*          <<entity>>   user/, flight/, booking/, promotion/
  com.flyres.control.*         <<control>>  one *Controller per major use case; strategy/ for patterns
  com.flyres.repository.*      repository interfaces only
  com.flyres.data              DatabaseManager (Singleton), TransactionRunner
  com.flyres.data.sqlite.*     Sqlite*Repository implementations, the ONLY place SQL lives
  com.flyres.common.*          exception/, security/, validation/
  src/main/resources/db/       schema.sql, seed.sql
frontend/                      presentation layer (JavaFX)
  com.flyres.ui                Launcher (main), FlyResApp (Application), AppSession (the logged-in user)
  com.flyres.ui.navigation     SceneRouter, ViewId, ViewContext
  com.flyres.ui.component      Toasts, ConfirmDialog, FormValidator, ErrorReporter, FlightTable, SeatMapView, PaymentForm, TripTable, Formats
  com.flyres.ui.view.*         <<boundary>> *ViewController classes, grouped by feature (shell/ is the app frame)
  src/main/resources/com/flyres/ui/
    fxml/                      one FXML file per screen, mirroring ui.view.*
    css/flyres.css             app styles on top of AtlantaFX Primer Light
docs/adr/                      Architecture Decision Records: one per feature, explaining what and why
docs/diagrams/                 PlantUML sources for the design document's UML diagrams
gradle/libs.versions.toml      every dependency version, in one place
```

---

## Architecture rules

The project is graded on design quality and traceability as much as on features. `ArchitectureTest` (in `frontend/src/test`) enforces rules 1 to 5, so a failing build means the design is wrong. **Fix the code, not the test.**

1. `frontend` uses only `FlyResBackend`, `control`, `domain` and `common.exception`. It never touches `repository`, `data` or JDBC.
2. `backend` never depends on JavaFX.
3. `control` depends on `repository` **interfaces**, never on `data.sqlite` classes. `FlyResBackend` injects the implementations through constructors.
4. `domain` depends only on `domain` and `common`.
5. SQL lives only in `data.sqlite` and `resources/db/*.sql`.
6. `*ViewController` classes contain no business rules. A view controller reads input, calls one control method, then shows the result or the error.
7. Role checks happen in the control. Each restricted control method takes the acting `User` and throws `AccessDeniedException` when the role is wrong. Hiding a button is only cosmetic.

### Naming

| Kind | Stereotype | Package | Example |
| --- | --- | --- | --- |
| Domain object | `<<entity>>` | `domain.*` | `Flight`, `Reservation` |
| Use-case coordinator | `<<control>>` | `control` | `BookingController` |
| JavaFX FXML controller | `<<boundary>>` | `ui.view.*` | `FlightSearchViewController` |
| Data access | none | `repository` / `data.sqlite` | `FlightRepository` / `SqliteFlightRepository` |

A JavaFX class is never named `*Controller` without `View`. `ArchitectureTest` checks this too.

The set of control classes is fixed: `AuthenticationController`, `FlightSearchController`, `BookingController`, `PaymentController`, `FlightManagementController`, `CustomerManagementController` and `PromotionController`. Add methods to these rather than creating new controls, because the sequence diagrams depend on them.

---

## Developing a feature

Work happens on GitHub issues titled `FLY-nn`, grouped into milestones (see the [issues](https://github.com/NotAlpha45/FlyRes/issues) and [milestones](https://github.com/NotAlpha45/FlyRes/milestones)). Each issue is labelled **Core Feature**, **Enhancement** or **Bug**. A `FLY-nn` number is not the same as the GitHub issue number (`#nn`), so check both.

1. Read the issue and its acceptance criteria. Check that its dependencies are merged.
2. Branch from `master`: `feature/FLY-<nn>-short-name`, created with `git switch -c <branch> --no-track origin/master` and pushed with `git push -u origin <branch>`. A branch that tracks `master` would push straight to `master`.
3. Build from the bottom up:
   `schema.sql` → `domain` → `repository` interface → `data.sqlite` implementation → `control` (with role checks) → wire it in `FlyResBackend` → FXML + `*ViewController`.
4. Write tests alongside the control code (see [Testing](#testing)).
5. Run `./gradlew build`. Then reset the database and run `./gradlew run`, and walk through every acceptance criterion by hand.
6. If you added a class or a public control method, update `docs/diagrams/class-diagram.puml`.
   Write the feature's ADR in `docs/adr/` (see [docs/adr/README.md](docs/adr/README.md)): what the feature does, how it is built, and why, with the options considered.
7. **Commit step by step, not in one large commit:** one small commit per layer or step (domain, repository, control + tests, wiring, UI, docs), each building on its own. Commit messages follow `FLY-<nn>: <imperative summary> (#<GitHub issue>)`, for example `FLY-14: book flight in a single transaction (#16)`. FLY numbers and GitHub issue numbers differ, so always include the `#`.
8. Open a PR against `master` with `Closes #<issue>` and the acceptance checklist ticked. Never push to `master` directly. After resolving merge conflicts, run `./gradlew build` before committing the merge.

### Coding conventions

- **Java 21.** Use `record` for immutable value objects and regular classes for entities with identity and state.
- **No frameworks:** no Spring, no ORM, no Lombok, no DI container. Wire objects with plain constructors in `FlyResBackend`.
- **Money** is a `long` number of cents everywhere, including the DB (`INTEGER`). Format it only in the UI.
- **Time** uses `java.time` only and is stored as ISO-8601 `TEXT`. Inject a `Clock` (and a `Random`) instead of calling `LocalDateTime.now()` or `new Random()` in a control.
- **SQL** always uses `PreparedStatement` with `?` parameters. Never concatenate SQL strings. Every multi-step write runs in one transaction.
- **Exceptions:** controls throw `ValidationException`, `NotFoundException`, `AccessDeniedException` or `BookingException`. View controllers catch them and show them inline or as a toast. Never swallow an exception.
- **Security:** never store or log plain passwords, full card numbers or CVVs.
- **Dependencies:** ask the team before adding one. The approved set is JavaFX, AtlantaFX, sqlite-jdbc, JUnit 5, ArchUnit and the Shadow plugin. Versions live in `gradle/libs.versions.toml`.

### UI conventions

- One FXML file per screen under `fxml/<feature>/`. All navigation goes through `SceneRouter` inside a single window.
- **No inline styles** (`style="..."` or `setStyle`). Use CSS classes from `flyres.css` and the AtlantaFX theme classes such as `title-1` and `text-muted`.
- Keep spacing on an 8 px scale and use cards for grouped content.
- Show validation errors inline under the field and success as a toast.
- Every destructive action (cancel, archive) asks for confirmation and says what will happen.
- **Errors:** a view controller catches the business exceptions it expects (`ValidationException`, `BookingException`, `AccessDeniedException`, `NotFoundException`) and shows them inline or as a specific toast. Don't catch anything else. `ErrorReporter` (installed in `FlyResApp.start`) catches every other exception, logs the stack trace and shows a generic error toast. If the database can't be opened at startup, it shows a dialog and exits. Never put exception text, SQL or file paths in the UI.

The **Components** screen in the sidebar shows every shared piece: cards, buttons, a table with its empty state, a form with inline errors, toasts and the confirm dialog. Copy from it when you build a new screen.

It is a developer screen, so it only appears in development runs:

- `./gradlew run` shows it. The run task sets the system property `flyres.dev=true`.
- The release JAR (`java -jar frontend/build/libs/FlyRes.jar`) hides it for every role, so it never shows up in the demo.
- To see it from the JAR anyway, run `java -Dflyres.dev=true -jar frontend/build/libs/FlyRes.jar`.

| Need | Use |
| --- | --- |
| Success or error message | `Toasts.success(node, "Booking confirmed.")` or `Toasts.error(node, ...)` |
| Confirm a destructive action | `if (ConfirmDialog.show(node, "Cancel booking?", "You will be fully refunded.", "Cancel booking")) { ... }` |
| Inline field errors | `new FormValidator().field("email", emailField, emailError)`, then `showError("email", message)` |
| Group content | a `VBox` with style class `card` and a `card-title` label |
| Empty list | `table.setPlaceholder(label)` with style class `empty-state` |
| Unexpected error | nothing to do: `ErrorReporter` shows a generic toast and logs it |
| List of flights | `FlightTable` (`setEmptyMessage`, `addActionColumn` for a per-row button) |
| Pick or show seats | `SeatMapView` (`setSeats`, `selectedSeatProperty`, `setHighlightedSeat` for "your seat", `setReadOnly`) |
| Money, dates, durations | `Formats.money(cents)`, `Formats.dateTime(...)`, `Formats.duration(...)`; never format in the backend |
| Card payment form | `PaymentForm` (`toDetails()`, `showErrors(e.getFieldErrors())`, `clearCvv()` after a decline) |
| List of a customer's trips | `TripTable` (`addActionColumn` also handles double-click; `TripTable.statusBadge(trip)` for a status badge elsewhere) |

#### Adding a screen

1. Create `fxml/<feature>/<Name>View.fxml` with root style class `page`, and its controller `ui.view.<feature>.<Name>ViewController`.
2. Add an entry to `ViewId` with its title and FXML path. Use `inShell = false` for full-window screens such as login.
3. Navigate to it with `router.goTo(ViewId.<NAME>)`. Shell screens appear in the sidebar automatically.

---

## Testing

- Tests use **JUnit 5** and run with `./gradlew test`. HTML reports are written to `<module>/build/reports/tests/test/index.html`.
- Backend tests get a fresh in-memory database per test from `DatabaseManager.forTesting()`. They never touch `~/.flyres`.
- Every new control method needs at least one success test and one failure test (wrong role, invalid input or a broken business rule).
- `Reservation` and `Payment` state transitions are tested, including illegal ones.
- Test names follow `methodName_condition_expectedResult`, for example `book_seatAlreadyTaken_throwsBookingException`.
- The UI is verified by hand against each issue's acceptance criteria. There are no automated UI tests.

---

## Demo accounts

The seed data creates these accounts. They are demo values for a local course project.

| Role | Email | Password |
| --- | --- | --- |
| Admin | `admin@flyres.ca` | `Admin#2026` |
| Agent | `agent@flyres.ca` | `Agent#2026` |
| Customer | `maya@example.com` | `Customer#2026` |
| Customer | `omar@example.com` | `Customer#2026` |

The seed also adds 7 Canadian airports, 3 airlines, 5 aircraft and 17 flights over the next two weeks (one of them archived, one leaving three hours after the database is created). It includes a few bookings for Maya and Omar, and promotions for this month and next. Three of this month's four promotions are route discounts (Calgary–Vancouver, Toronto–Montréal, Calgary–Edmonton) that a customer can apply at payment once they have received them. Flight dates are relative to the day the database is created, so reset the database if the demo flights have departed.

### Demo cards

Payments are simulated. Use any future expiry date and any 3-digit security code.

| Card number | Result |
| --- | --- |
| `4242 4242 4242 4242` | Approved |
| `4000 0000 0000 0002` (any valid number ending in `0002`) | Declined: "Your card was declined. No charge was made." |
| A number that fails the Luhn check, e.g. `4242 4242 4242 4241` | Inline error: "This card number is not valid." |

Only the cardholder name and the last 4 digits are stored. The full number and the CVV are never saved or logged.

---

## Troubleshooting

| Problem | Fix |
| --- | --- |
| The first build is slow or seems to hang | It is downloading Gradle, JDK 21 and the dependencies. Let it finish. |
| `Unsupported class file major version` in your IDE | Set the project SDK to JDK 21. Gradle's copy lives under `~/.gradle/jdks`. |
| The app shows old data after a schema change | Reset the database (see [Resetting the database](#resetting-the-database)). |
| "FlyRes could not start" dialog | The database file is locked by another program or is corrupt. Close other programs using `~/.flyres/flyres.db`; if it persists, reset the database. The console log has the details. |
| `ArchitectureTest` fails | Your code broke a layering rule, and the failure message names the class. Fix the dependency rather than the test. |
| IntelliJ or VS Code doesn't see the new modules | Reimport or reload the Gradle project. |
