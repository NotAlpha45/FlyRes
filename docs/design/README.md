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
- [ ] **Class views:** add new public classes and control methods to the matching `class-design-*.puml` (users-flights, booking, controls, data, boundary). Keep each one readable on a page: the export prints its label size.
- [ ] **Package diagram:** add new packages or classes.
- [ ] **Sequences:** add or replace a sequence if the feature is a major use case (archive flight).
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

## PDF export

`export_pdf.py` turns `design-document.md` into an A4 PDF with headless Chrome or Chromium. It is a documentation tool only: it is not part of the Gradle build or the app.

```bash
./gradlew renderDiagrams                              # the PDF embeds docs/diagrams/out/*.svg
python -m pip install -r docs/design/requirements.txt  # the Markdown package
python docs/design/export_pdf.py                      # writes docs/design/FlyRes-Design-Document.pdf
```

It finds Chrome or Edge on macOS, Windows and Linux; set `CHROME_BIN` to the executable if it is elsewhere.

How it lays out diagrams, so their labels stay readable (PlantUML text is about 9 pt at full size):

- A diagram whose labels stay at 7 pt or more in the A4 text column stays inline.
- Any other diagram gets a page of its own, with its section heading on top and, when it is short, the explanation that follows it. Every diagram page is A3 landscape, so the PDF has only two page sizes: A4 portrait for text and A3 landscape for diagrams. Diagrams are never enlarged past 100 %; the densest ones come out at 4-6 pt, and since they are vector graphics they stay sharp when zoomed in. An explanation joins the page only if it costs at most 15 % of the diagram's size and the labels stay at 7.5 pt or more.
- The script prints each diagram's page and label size.
- Long code spans and table cells wrap. Anything wider than the page would make Chrome shrink *every* page to fit.

The PDF is meant to be read on screen and zoomed into where a diagram is dense. Printing it on A4 would shrink the diagram pages by about a third. Check the pages, links and diagram legibility before submitting. Commit the PDF only at the final pass.

## Notation

In the use-case scenarios (§4), candidate classes are `<ins>Class</ins>` (single underline). Candidate operations are `<ins><ins>operation()</ins></ins>`, double-underlined in the PDF. GitHub can't draw a double underline, so operations also end in `()`.

## Coverage of spec §7.1

| Item | Content | Status |
| --- | --- | --- |
| A | Introduction, processes, 4 activity diagrams (login, browse and select, book, pay) | Done |
| B | Use-case diagram (all §3.1–3.7 requirements) | Done; status column follows the features |
| C | 3 scenarios with underlined candidate classes and operations | Done: Book a flight, Cancel a reservation, Remove an outdated flight |
| D | 4 sequence diagrams (7 drawn) | Done: 1–4 are search, book (with offers), remove an outdated flight and monthly promotions; 5–7 add cancel, login and add flight |
| E | System, payment and reservation state diagrams | Done; the system diagram includes the monthly promotions check |
| F | Class diagram with stereotypes, multiplicities and patterns | Done as five views (users and flights, bookings and promotions, controls, data access, boundaries) for current code, including archiving (FLY-20), promotions and offer discounts (FLY-21/22) and Home dashboards (FLY-25) |
| G | Package diagram with layers and rules | Done |
| — | Traceability table, NFRs, ADR index | Done for current code |
| — | PDF export (`FlyRes-Design-Document.pdf`) | Tool chosen (`export_pdf.py`, see below). Export and commit the PDF at the final pass only; it goes stale with every feature |
