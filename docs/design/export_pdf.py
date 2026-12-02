#!/usr/bin/env python3
"""Export the FlyRes Markdown design report to a paginated PDF with Chrome."""

from __future__ import annotations

import os
from pathlib import Path
import shutil
import subprocess
import tempfile

import markdown


HERE = Path(__file__).resolve().parent
SOURCE = HERE / "design-document.md"
OUTPUT = HERE / "FlyRes-Design-Document.pdf"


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


def main() -> None:
    report = markdown.markdown(
        SOURCE.read_text(encoding="utf-8"),
        extensions=["tables", "fenced_code", "sane_lists", "toc"],
        output_format="html",
    )
    html = f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<base href="{HERE.as_uri()}/">
<title>FlyRes Design Document</title>
<style>
@page {{ size: A4; margin: 17mm 16mm 19mm; }}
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
th, td {{ border: 1px solid #ccd6e0; padding: 4pt 5pt; vertical-align: top; }}
tr {{ break-inside: avoid; }}
ul, ol {{ padding-left: 20pt; margin: 5pt 0 9pt; }}
li {{ margin: 2pt 0; }}
blockquote {{ margin: 9pt 0; padding: 5pt 10pt; border-left: 3px solid #7894b2; background: #f5f8fb; }}
code {{ font: 8.5pt Menlo, Consolas, monospace; background: #f1f3f5; padding: 1pt 2pt; }}
pre {{ white-space: pre-wrap; padding: 8pt; background: #f1f3f5; break-inside: avoid; }}
img {{ display: block; max-width: 100%; max-height: 245mm; height: auto; margin: 10pt auto 14pt; break-inside: avoid; }}
ins {{ text-decoration: underline; text-decoration-thickness: 1px; }}
hr {{ border: 0; border-top: 1px solid #ccd6e0; margin: 18pt 0; }}
</style></head><body>{report}</body></html>"""

    chrome = chrome_binary()
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="flyres-design-pdf-") as temp:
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
        )
    print(f"Wrote {OUTPUT}")


if __name__ == "__main__":
    main()
