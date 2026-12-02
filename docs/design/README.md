# FLY-23 design document

The report source is [`design-document.md`](design-document.md). The exported submission PDF is [`FlyRes-Design-Document.pdf`](FlyRes-Design-Document.pdf). Diagram sources live in `docs/diagrams/*.puml`; rendered SVGs are committed under `docs/diagrams/out/`.

## Refreshing the deliverable

1. Update the Markdown and PlantUML sources to match the Java implementation.
2. Render all diagrams with `./gradlew renderDiagrams`.
3. Install the documentation-only Python dependency with `python3 -m pip install -r docs/design/requirements.txt`, then run `python3 docs/design/export_pdf.py`. Chrome or Chromium must be installed; set `CHROME_BIN` if it is not on the default path. The exporter writes `FlyRes-Design-Document.pdf` beside this README and preserves the relative SVG links, tables and underlined scenario notation.
4. Review the PDF pages, references and diagram legibility before submitting.

The design report describes the current implementation. It includes the four core activity diagrams, use-case coverage, three scenarios, four core sequences plus supplementary sequences, system/payment/reservation states, class and package diagrams, traceability, non-functional requirements, ADR references and the ER diagram.
