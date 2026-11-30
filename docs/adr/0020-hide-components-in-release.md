# ADR-0020: Hide the developer Components screen in the release JAR

- **Status:** Accepted
- **Date:** 2026-11-29
- **Issue:** FLY-27 (#29)
- **Control(s):** none (presentation and build only)

## Context

The **Components** screen (`ViewId.COMPONENT_DEMO`, FLY-03) shows every shared UI piece: cards, tables with empty states, inline errors, toasts and the confirm dialog. It helps whoever builds the next screen. But it was listed in the sidebar for every role, so it would ship in the graded `FlyRes.jar` and appear in the demo, next to real features.

## Feature overview

- **`./gradlew run`** shows **Components** in the sidebar for every role, as before.
- **`java -jar frontend/build/libs/FlyRes.jar`** hides it for every role.
- **`java -Dflyres.dev=true -jar frontend/build/libs/FlyRes.jar`** shows it again.

The README's "UI conventions" section explains all three.

## Design

| Where | Change |
| --- | --- |
| `ViewId` (`ui.navigation`) | `DEV_MODE_PROPERTY = "flyres.dev"`; a `DEVELOPER_ONLY` set holding `COMPONENT_DEMO`; `sidebarItems(role)` leaves those screens out unless `isDevMode()`. A package-private `sidebarItems(role, devMode)` lets tests check both modes without changing global state. |
| `frontend/build.gradle.kts` | The `run` task sets the system property `flyres.dev=true`. The shadow JAR has no such setting, so the property is absent when it runs. |
| `README.md` | How to see the screen, and that the JAR hides it. |

## Decisions

### D1. A system property set by the run task

- **Options:**
  - A. Delete the screen.
  - B. Exclude its classes and FXML from the shadow JAR.
  - C. A system property, `flyres.dev=true`, set by `./gradlew run` and absent from `java -jar`.
- **Decision:** C.
- **Why:** the issue keeps the screen ("it stays useful while building screens"), so A is out.
  - B would make the JAR and development builds differ in content, and would need a build rule that could break silently.
  - With C, the same JAR can still show the screen when a developer asks for it (`-Dflyres.dev=true`), and the rule lives in one testable method.
  - A command-line property needs no file and nothing to forget to remove before submission.

### D2. Hide it from the sidebar only

- **Options:**
  - A. Also block navigating to `COMPONENT_DEMO` in the router.
  - B. Only leave it out of the sidebar.
- **Decision:** B.
- **Why:** the sidebar is the only way to reach the screen, so hiding the entry removes it from every user's path. The screen holds no data and calls no control method, so there is nothing to protect.
  - A would add a check to `SceneRouter.goTo` for no user-visible effect.

### D3. A developer-only set, not a fake role

- **Options:**
  - A. Give `COMPONENT_DEMO` no roles in release builds.
  - B. Keep its roles and add a separate `DEVELOPER_ONLY` set that `sidebarItems` filters.
- **Decision:** B.
- **Why:** "which roles see it" and "is it a developer screen" are different questions. Keeping them apart leaves the roles readable, and lets more developer screens be added to one set.

## Consequences

- The release JAR shows only real features in the sidebar.
- Developers see **Components** with the usual `./gradlew run`.
- An IDE run configuration that launches `Launcher` directly doesn't set the property, so it hides the screen unless `-Dflyres.dev=true` is added as a VM option. The README mentions the property.

## Verification

- **`ViewIdTest` (5 tests):**
  - off for every role;
  - on for every role, listed last;
  - turning it off removes nothing else;
  - the admin's release sidebar is exactly Home, Flight schedule, Flights, Routes, Aircraft, My account;
  - `isDevMode` follows the system property, which the test restores afterwards.
- **By hand:**
  1. `./gradlew run`: **Components** is listed.
  2. `./gradlew :frontend:shadowJar && java -jar frontend/build/libs/FlyRes.jar`: it isn't listed for the admin, agent or customer.
  3. `java -Dflyres.dev=true -jar frontend/build/libs/FlyRes.jar`: it is listed.
