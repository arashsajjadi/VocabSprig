#!/usr/bin/env python3
"""One table of the gates and outcomes across runs: summarize.py DIR... (each a harness --out directory)."""

import json
import re
import sys
from datetime import datetime
from pathlib import Path

GATES = {
    "Valid 1st (≥99%)": "Structured record valid on the first attempt",
    "Usage (≥90%)": "Target-word usage judged correctly",
    "False fix (≤5%)": "Mandatory corrections of acceptable text",
}
BULLETS = {"Missed errors": "Errors missed", "Exact fix": "Corrections that match a reference exactly"}
OVERALL = {"Passed": "Passed", "Invalid": "Record still invalid after one retry", "Errors": "Run errors"}


def short(text):
    """'95.7% (978 of 1022; …)' as '95.7'."""
    match = re.match(r"([\d.]+)%", text)
    return match.group(1) if match else text


def summary(directory):
    report = (directory / "report.md").read_text()
    run = json.loads((directory / "run.json").read_text())
    cells = {}
    for name, label in {**GATES, **OVERALL}.items():
        match = re.search(rf"^\| {re.escape(label)} \|(?: [^|]*\|)? ([^|]*) \|$", report, re.M)
        cells[name] = short(match.group(1).strip()) if match else "—"
    for name, label in BULLETS.items():
        match = re.search(rf"^- {re.escape(label)}[^:]*: (.*)$", report, re.M)
        cells[name] = short(match.group(1)) if match else "—"
    try:
        started, finished = (datetime.fromisoformat(run[k].replace("Z", "+00:00")) for k in ("started", "finished"))
        cells["Minutes"] = f"{(finished - started).total_seconds() / 60:.0f}"
    except KeyError:
        cells["Minutes"] = "—"
    return run["model"], cells


def main():
    rows = [summary(Path(d)) for d in sys.argv[1:] if (Path(d) / "report.md").is_file()]
    if not rows:
        raise SystemExit("No finished runs")
    columns = list(rows[0][1])
    print("| Model | " + " | ".join(columns) + " |")
    print("|---" * (len(columns) + 1) + "|")
    for model, cells in sorted(rows, key=lambda r: -float(r[1]["Passed"]) if r[1]["Passed"][:1].isdigit() else 0):
        print(f"| {model} | " + " | ".join(cells[c] for c in columns) + " |")


if __name__ == "__main__":
    main()
