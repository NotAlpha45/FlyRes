#!/usr/bin/env python3
"""Export the FlyRes Markdown design report to a paginated PDF with Chrome.

Diagrams that would shrink until their labels are hard to read get a page of their own, sized (A4 up to A0, as
large as needed) and turned so their text stays readable. The section heading and its short explanation move onto
that page above the diagram (the explanation only when it is short), so a heading is never stranded on the page
before. See "PDF export" in README.md.
"""

from __future__ import annotations

from dataclasses import dataclass
from html.parser import HTMLParser
import html as html_lib
import math
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

import markdown


HERE = Path(__file__).resolve().parent
SOURCE = HERE / "design-document.md"
OUTPUT = HERE / "FlyRes-Design-Document.pdf"

MM_PER_PX = 25.4 / 96
# PlantUML's default 12 px font is 9 pt at full size (style.iuml).
DIAGRAM_TEXT_PT = 9.0
# Below this the labels get hard to read, so the diagram leaves the text flow.
INLINE_MIN_PT = 7.0
# What a diagram page aims for (full size is 9 pt). The PDF is read on screen, so pages go up to A0.
PAGE_TARGET_PT = 8.0
# The text column of the A4 portrait body pages (see @page below), less room for the image's own margins.
INLINE_BOX_MM = (178.0, 235.0)
DIAGRAM_MARGIN_MM = 10.0
CAPTION_MM = 10.0
# A short explanation may share the diagram's page if it shrinks the diagram by at most this much.
NOTES_MAX_SHRINK = 0.15
# ...and only while its labels stay at least this large.
NOTES_MIN_PT = 7.5
# Body text is 10 pt Arial with 1.48 line height; these estimates err on the generous side.
CHAR_MM = 1.9
LINE_MM = 5.4
BLOCK_GAP_MM = 4.0
HEADING_MM = 14.0


@dataclass(frozen=True)
class PageFormat:
    name: str
    width_mm: float
    height_mm: float

    @property
    def content_width(self) -> float:
        return self.width_mm - 2 * DIAGRAM_MARGIN_MM

    @property
    def content_height(self) -> float:
        return self.height_mm - 2 * DIAGRAM_MARGIN_MM


# Portrait and landscape of each paper size, smallest first (choose_page relies on the pairs).
DIAGRAM_PAGES = [
    PageFormat("a4-portrait", 210, 297),
    PageFormat("a4-landscape", 297, 210),
    PageFormat("a3-portrait", 297, 420),
    PageFormat("a3-landscape", 420, 297),
    PageFormat("a2-portrait", 420, 594),
    PageFormat("a2-landscape", 594, 420),
    PageFormat("a1-portrait", 594, 841),
    PageFormat("a1-landscape", 841, 594),
    PageFormat("a0-portrait", 841, 1189),
    PageFormat("a0-landscape", 1189, 841),
]

DIAGRAM_BLOCK = re.compile(r'^<p>\s*<img alt="(?P<alt>[^"]*)" src="(?P<src>[^"]+\.svg)"\s*/?>\s*</p>$', re.S)
HEADING_BLOCK = re.compile(r"^<h[2-4][\s>]")
STOP_BLOCK = re.compile(r"^<(h[1-6]|hr|table)[\s>/]")
VIEWBOX = re.compile(r'viewBox="[\d.]+ [\d.]+ ([\d.]+) ([\d.]+)"')


class _TopLevelBlocks(HTMLParser):
    """Finds where each top-level element of the Markdown output starts."""

    VOID = {"hr", "br", "img", "input", "meta", "link"}

    def __init__(self) -> None:
        super().__init__(convert_charrefs=False)
        self.depth = 0
        self.starts: list[tuple[int, int]] = []

    def handle_starttag(self, tag: str, attrs) -> None:
        if self.depth == 0:
            self.starts.append(self.getpos())
        if tag not in self.VOID:
            self.depth += 1

    def handle_startendtag(self, tag: str, attrs) -> None:
        if self.depth == 0:
            self.starts.append(self.getpos())

    def handle_endtag(self, tag: str) -> None:
        if tag not in self.VOID:
            self.depth -= 1


def split_blocks(report: str) -> list[str]:
    parser = _TopLevelBlocks()
    parser.feed(report)
    line_offsets = [0]
    for line in report.splitlines(keepends=True):
        line_offsets.append(line_offsets[-1] + len(line))
    starts = [line_offsets[line - 1] + column for line, column in parser.starts] + [len(report)]
    return [report[a:b].strip() for a, b in zip(starts, starts[1:]) if report[a:b].strip()]


def chrome_binary() -> str:
    configured = os.environ.get("CHROME_BIN")
    program_files = [os.environ.get(name) for name in ("PROGRAMFILES", "PROGRAMFILES(X86)", "LOCALAPPDATA")]
    candidates = [
        configured,
        "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
        *[str(Path(base) / "Google" / "Chrome" / "Application" / "chrome.exe") for base in program_files if base],
        *[str(Path(base) / "Microsoft" / "Edge" / "Application" / "msedge.exe") for base in program_files if base],
        shutil.which("google-chrome"),
        shutil.which("chromium"),
        shutil.which("chromium-browser"),
        shutil.which("chrome"),
    ]
    for candidate in candidates:
        if candidate and Path(candidate).is_file():
            return candidate
    raise SystemExit("Chrome, Chromium or Edge is required. Set CHROME_BIN to its executable path.")


def natural_size_mm(svg: Path) -> tuple[float, float]:
    """The diagram's size in mm at 100 %, from its viewBox."""
    match = VIEWBOX.search(svg.read_text(encoding="utf-8")[:4000])
    if not match:
        raise SystemExit(f"{svg} has no viewBox; render it with ./gradlew renderDiagrams")
    return float(match.group(1)) * MM_PER_PX, float(match.group(2)) * MM_PER_PX


def fit(size: tuple[float, float], box: tuple[float, float]) -> float:
    """The scale that fits {@code size} in {@code box}, never enlarging."""
    return min(1.0, box[0] / size[0], box[1] / size[1]) if box[1] > 0 else 0.0


def text_height_mm(blocks: list[str], width_mm: float) -> float:
    """A generous estimate of how tall {@code blocks} set as body text at {@code width_mm} will be."""
    chars_per_line = max(20, int(width_mm / CHAR_MM))
    height = 0.0
    for block in blocks:
        if HEADING_BLOCK.match(block):
            height += HEADING_MM
            continue
        items = re.findall(r"<li[\s>].*?</li>", block, flags=re.S) or [block]
        for item in items:
            text = html_lib.unescape(re.sub(r"<[^>]+>", "", item)).strip()
            height += max(1, math.ceil(len(text) / chars_per_line)) * LINE_MM
        height += BLOCK_GAP_MM
    return height


def choose_page(size: tuple[float, float], header: list[str]) -> tuple[PageFormat, float]:
    """The smallest paper size on which the diagram's labels reach PAGE_TARGET_PT, in whichever orientation shows
    it larger; else the page that gets closest."""
    def scale_on(page: PageFormat) -> float:
        free = page.content_height - CAPTION_MM - text_height_mm(header, page.content_width)
        return fit(size, (page.content_width, free))
    # Pages come in portrait/landscape pairs of the same paper size, smallest first.
    for portrait, landscape in zip(DIAGRAM_PAGES[0::2], DIAGRAM_PAGES[1::2]):
        page = max((portrait, landscape), key=scale_on)
        if scale_on(page) * DIAGRAM_TEXT_PT >= PAGE_TARGET_PT:
            return page, scale_on(page)
    best = max(DIAGRAM_PAGES, key=scale_on)
    return best, scale_on(best)


def layout(report: str, placements: list[str]) -> str:
    blocks = split_blocks(report)
    out: list[str] = []
    i = 0
    while i < len(blocks):
        match = DIAGRAM_BLOCK.match(blocks[i])
        if not match:
            out.append(blocks[i])
            i += 1
            continue
        alt, src = match.group("alt"), match.group("src")
        size = natural_size_mm((HERE / src).resolve())
        inline = fit(size, INLINE_BOX_MM)
        if inline * DIAGRAM_TEXT_PT >= INLINE_MIN_PT:
            placements.append(f"  inline        {inline * DIAGRAM_TEXT_PT:4.1f} pt  {Path(src).name}")
            out.append(f'<img class="diagram" alt="{alt}" src="{src}" '
                       f'style="width:{size[0] * inline:.1f}mm;height:{size[1] * inline:.1f}mm">')
            i += 1
            continue

        # The heading right before the diagram moves onto its page.
        heading = [out.pop()] if out and HEADING_BLOCK.match(out[-1]) else []
        # So does the explanation after it, up to the next heading or diagram, when it is short.
        j = i + 1
        while j < len(blocks) and not STOP_BLOCK.match(blocks[j]) and not DIAGRAM_BLOCK.match(blocks[j]):
            j += 1
        notes = blocks[i + 1:j]
        # The page is chosen for the diagram (and its heading) alone. The notes come along when they cost the
        # diagram at most NOTES_MAX_SHRINK of its size there; otherwise they stay in the text flow after it.
        page, scale = choose_page(size, heading)
        free = page.content_height - CAPTION_MM - text_height_mm(heading + notes, page.content_width)
        with_notes = fit(size, (page.content_width, free))
        if (notes and with_notes >= (1 - NOTES_MAX_SHRINK) * scale
                and with_notes * DIAGRAM_TEXT_PT >= min(NOTES_MIN_PT, scale * DIAGRAM_TEXT_PT)):
            scale = with_notes
        else:
            notes = []
            j = i + 1
        placements.append(f"  {page.name:13} {scale * DIAGRAM_TEXT_PT:4.1f} pt  {Path(src).name}")
        out.append(
            f'<section class="diagram-page {page.name}" style="height:{page.content_height:.1f}mm">'
            f'<div class="diagram-notes">{"".join(heading + notes)}</div>'
            f'<div class="diagram-frame"><img alt="{alt}" src="{src}" '
            f'style="max-width:min(100%,{size[0]:.1f}mm);max-height:min(100%,{size[1]:.1f}mm)"></div>'
            f'<p class="diagram-caption">{alt}</p></section>')
        i = j
    return "\n".join(out)


def page_css() -> str:
    rules = []
    for page in DIAGRAM_PAGES:
        # Explicit millimetres: Chrome knows the A4 and A3 keywords but not A2, A1 or A0.
        rules.append(f"@page {page.name} {{ size: {page.width_mm}mm {page.height_mm}mm; "
                     f"margin: {DIAGRAM_MARGIN_MM}mm; }}")
        rules.append(f".diagram-page.{page.name} {{ page: {page.name}; }}")
    return "\n".join(rules)


def main() -> None:
    report = markdown.markdown(
        SOURCE.read_text(encoding="utf-8"),
        extensions=["tables", "fenced_code", "sane_lists", "toc"],
        output_format="html",
    )
    placements: list[str] = []
    report = layout(report, placements)

    html = f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<base href="{HERE.as_uri()}/">
<title>FlyRes Design Document</title>
<style>
@page {{ size: A4; margin: 17mm 16mm 19mm; }}
{page_css()}
* {{ box-sizing: border-box; }}
body {{ color: #18212b; font: 10pt/1.48 Arial, Helvetica, sans-serif; }}
h1, h2, h3, h4 {{ color: #152c49; line-height: 1.2; break-after: avoid-page; }}
h1 {{ font-size: 25pt; margin: 0 0 12pt; }}
h2 {{ font-size: 17pt; margin: 26pt 0 10pt; padding-bottom: 4pt; border-bottom: 1px solid #9ab0c8; }}
h3 {{ font-size: 12.5pt; margin: 18pt 0 7pt; }}
h4 {{ font-size: 11pt; margin: 14pt 0 6pt; }}
p {{ margin: 5pt 0 8pt; orphans: 3; widows: 3; }}
a {{ color: #245a91; text-decoration: none; }}
table {{ width: 100%; border-collapse: collapse; margin: 8pt 0 12pt; font-size: 8.5pt; }}
thead {{ display: table-header-group; }}
th {{ color: #152c49; background: #edf3f8; text-align: left; }}
th, td {{ border: 1px solid #ccd6e0; padding: 4pt 5pt; vertical-align: top; overflow-wrap: anywhere; }}
tr {{ break-inside: avoid; }}
ul, ol {{ padding-left: 20pt; margin: 5pt 0 9pt; }}
li {{ margin: 2pt 0; }}
blockquote {{ margin: 9pt 0; padding: 5pt 10pt; border-left: 3px solid #7894b2; background: #f5f8fb; }}
/* Long identifiers must wrap: anything wider than the page makes Chrome shrink every page to fit. */
code {{ font: 8.5pt Menlo, Consolas, monospace; background: #f1f3f5; padding: 1pt 2pt; overflow-wrap: anywhere; }}
pre {{ white-space: pre-wrap; padding: 8pt; background: #f1f3f5; break-inside: avoid; }}
img.diagram {{ display: block; margin: 10pt auto 14pt; break-inside: avoid; }}
/* A diagram page: heading and notes on top, then the diagram fills the rest, never beyond its natural size. */
.diagram-page {{ display: flex; flex-direction: column; break-before: page; break-after: page;
  break-inside: avoid; overflow: hidden; }}
.diagram-notes {{ flex: none; }}
.diagram-notes > :first-child {{ margin-top: 0; }}
.diagram-frame {{ flex: 1 1 auto; min-height: 0; display: flex; align-items: center; justify-content: center; }}
.diagram-frame img {{ display: block; width: auto; height: auto; max-width: 100%; max-height: 100%;
  object-fit: contain; }}
.diagram-caption {{ flex: none; margin: 2mm 0 0; font-size: 9pt; color: #52606d; text-align: center; }}
ins {{ text-decoration: underline; text-decoration-thickness: 1px; }}
hr {{ border: 0; border-top: 1px solid #ccd6e0; margin: 18pt 0; }}
</style></head><body>{report}</body></html>"""

    chrome = chrome_binary()
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    # On Windows, Edge's crash reporter can keep a file in the profile open after exit; leave it to the OS.
    with tempfile.TemporaryDirectory(prefix="flyres-design-pdf-", ignore_cleanup_errors=True) as temp:
        temp_path = Path(temp)
        html_path = temp_path / "design-document.html"
        html_path.write_text(html, encoding="utf-8")
        subprocess.run(
            [
                chrome,
                "--headless",
                "--disable-gpu",
                "--disable-dev-shm-usage",
                "--no-sandbox",
                "--allow-file-access-from-files",
                "--no-pdf-header-footer",
                f"--user-data-dir={temp_path / 'chrome-profile'}",
                f"--print-to-pdf={OUTPUT}",
                html_path.as_uri(),
            ],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
    print("Diagram placement (page, estimated label size, file):")
    print("\n".join(placements))
    print(f"Wrote {OUTPUT}")


if __name__ == "__main__":
    main()
