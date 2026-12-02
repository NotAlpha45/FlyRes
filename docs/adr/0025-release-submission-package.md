# ADR-0025: Build a platform-specific release submission package

- **Status:** Accepted
- **Date:** 2026-12-01
- **Issue:** FLY-24 (#26)

## Context

The course submission needs a runnable desktop application, a ZIP containing all Java sources, and a combined archive. The application uses JavaFX, whose native libraries vary by operating system. Demo data must be available on first launch without depending on the current working directory.

## Decision

- Use the existing Gradle Shadow plugin to create `frontend/build/libs/FlyRes.jar`, and include the Gradle project version in the JAR manifest and window title.
- Add `packageSubmission` as a single Gradle task that takes the outputs of `:frontend:shadowJar` and `packageSource`, so Gradle builds both first. The resulting archive contains `FlyRes.jar`, `FlyRes-source.zip` and the README, plus the design PDF once it has been exported at the final pass.
- Build a separate JAR on each target operating system. The JavaFX Gradle plugin resolves the native JavaFX artifacts for the build host; the README identifies the JAR as platform-specific and documents how to build it on Windows or macOS.
- Keep the SQLite database under the user's home directory and load schema/seed SQL from the application classpath. This makes first launch independent of where the JAR is started.

## Consequences

- A single command builds the hand-in files: `./gradlew packageSubmission`.
- The Java source archive preserves module and package paths and includes main and test sources, without compiled output.
- Submission archives are host-specific because the bundled JavaFX native libraries target the operating system used for the build.
- The app requires JDK 21 to run the JAR. It does not require a separately installed JavaFX runtime.

## Alternatives considered

- **Ship one JAR for every operating system:** JavaFX native libraries differ by platform, so one host-resolved Shadow JAR is not a portable cross-platform artifact.
- **Use `jpackage` installers:** installers are outside the issue scope and add platform-specific packaging and signing work.
- **Put the database beside the JAR:** this fails for read-only installation directories and makes behavior depend on the launch location. The user-home database is writable and stable across launch locations.
