# Design document (FLY-23)

The design document is [design-document.md](design-document.md), and its diagrams come from `docs/diagrams/*.puml`. Its last step is exporting the PDF `FlyRes-Design-Document.pdf`.

## Branch and sync workflow

The design document lives on the long-lived branch **`docs/FLY-23-design-document`**. It follows the code as features land.

After every feature merge into `master`:

1. Merge master into the branch. Use a merge, not a rebase, so the branch never needs a force-push.
   ```bash
   git switch docs/FLY-23-design-document
   git fetch origin && git merge origin/master
   ```
2. Update the document and diagrams for what the feature added, using the checklist below.
3. Render the diagrams and commit the sources together with `docs/diagrams/out/*.svg`:
   ```bash
   ./gradlew renderDiagrams
   ```

**Two things stay with the feature branches.** The doc branch never edits them:

- **The feature's ADR in `docs/adr/`.** The design document links to the ADRs; it doesn't change them.
- **`docs/diagrams/class-diagram.puml`.** It is the complete class map that each feature updates. The design document's class views (`class-design-*.puml`) are derived from it and from the code.

### Sync checklist for a new feature

- [ ] **Use cases:** mark the use case "Done" in §3.2, and update the diagram if a requirement changed.
- [ ] **Class views:** add new public classes and control methods to the matching `class-design-*.puml`.
- [ ] **Package diagram:** add new packages or classes.
- [ ] **Sequences:** add or replace a sequence if the feature is a major use case (archive flight, promotions).
- [ ] **State diagrams:** update them if a state machine changed.
- [ ] **Traceability (§9):** add a row with the boundary, control method, entities, diagrams and ADR link.
- [ ] **ADR table (§11):** add a row for the feature's ADR.
- [ ] **Tests (§10):** update the test count.
- [ ] **Render and commit:** run `./gradlew renderDiagrams` and commit the SVGs.

## Rendering

`./gradlew renderDiagrams` renders every `docs/diagrams/*.puml` to SVG in `docs/diagrams/out/`. These SVGs are committed so the document shows its diagrams on GitHub. For quick checks, `-PdiagramFormat=png` writes PNG previews to `build/diagram-preview/` instead.

PlantUML runs from a documentation-only Gradle configuration. It is not on the app's classpath and not in `FlyRes.jar`. Layout uses PlantUML's own engines, so no Graphviz install is needed:

- **ELK** for most diagrams;
- **Smetana** for any diagram that declares `!pragma layout smetana`, such as the use-case diagram.

`style.iuml` gives every diagram the same look. Include it with `!include style.iuml`.

## Notation

In the use-case scenarios (§4), candidate classes are `<ins>Class</ins>` (single underline). Candidate operations are `<ins><ins>operation()</ins></ins>`, double-underlined in the PDF. GitHub can't draw a double underline, so operations also end in `()`.

## Coverage of spec §7.1

| Item | Content | Status |
| --- | --- | --- |
| A | Introduction, processes, 4 activity diagrams (login, browse and select, book, pay) | Done |
| B | Use-case diagram (all §3.1–3.7 requirements) | Done; status column follows the features |
| C | 3 scenarios with underlined candidate classes and operations | Done: Book a flight, Cancel a reservation, Create customer profile. Swap in *Remove outdated flight* after FLY-20. |
| D | 4 sequence diagrams (5 drawn) | Done: search, book, cancel, login, add flight. Add archive flight (FLY-20) and promotions on login (FLY-22). |
| E | System, payment and reservation state diagrams | Done; the system diagram marks promotions as planned |
| F | Class diagram with stereotypes, multiplicities and patterns | Done for current code, including `FlightManagementController` (FLY-17–19) and account self-service (FLY-26); add `PromotionController` and promotion entities when built |
| G | Package diagram with layers and rules | Done |
| — | Traceability table, NFRs, ADR index | Done for current code |
| — | PDF export (`FlyRes-Design-Document.pdf`) | **Open**: choose the Markdown-to-PDF tool at the final pass |
