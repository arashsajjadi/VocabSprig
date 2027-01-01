#!/usr/bin/env python3
"""Compares runs on the cases they all answered, with the first one as the baseline.

    python3 -I tools/tutor-eval/compare.py BASE CAND... [--buckets]

Each argument is a run directory holding the harness's scored.jsonl and run.json; add ":first" to score the
judgements before the second look. Differences are tested pair by pair with the exact McNemar test.
"""

from __future__ import annotations

import argparse
import json
import math
import pathlib
import sys

ACCEPTABLE = {"no_change", "right_use", "other_class", "other_meaning", "unclear"}
FAULTY = {"correction", "wrong_use"}


def load(argument: str) -> tuple[str, dict, dict]:
    path, _, variant = argument.partition(":")
    directory = pathlib.Path(path)
    run = json.loads((directory / "run.json").read_text())
    rows = {}
    for line in (directory / "scored.jsonl").read_text().splitlines():
        row = json.loads(line)
        if variant == "first":
            row = row | {k: row.get(f"first{k[0].upper()}{k[1:]}") for k in ("outcome", "verdict", "harm")}
        row["harm"] = row.get("harm") or []
        rows[row["case"]] = row
    name = run["model"] + (" (first pass)" if variant == "first" else "")
    return name, rows, run


def decided(row: dict) -> bool:
    return row.get("verdict") not in (None, "missing")


def share(hits: int, of: int) -> str:
    if of == 0:
        return "—"
    z, p = 1.96, hits / of
    centre = (p + z * z / (2 * of)) / (1 + z * z / of)
    half = z * math.sqrt(p * (1 - p) / of + z * z / (4 * of * of)) / (1 + z * z / of)
    return f"{100 * p:.1f} ({hits}/{of}; {100 * max(0, centre - half):.1f}–{100 * min(1, centre + half):.1f})"


def mcnemar(b: int, c: int) -> float:
    n = b + c
    if n == 0:
        return 1.0
    return min(1.0, 2 * sum(math.comb(n, i) for i in range(min(b, c) + 1)) / 2**n)


def quantile(values: list[int], q: float) -> str:
    values = sorted(v for v in values if v)
    return str(values[round((len(values) - 1) * q)]) if values else "—"


def table(header: list[str], rows: list[list]) -> None:
    print("| " + " | ".join(header) + " |")
    print("|---" * len(header) + "|")
    for row in rows:
        print("| " + " | ".join(str(c) for c in row) + " |")
    print()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("runs", nargs="+")
    parser.add_argument("--buckets", action="store_true", help="also break pass rates down by bucket")
    args = parser.parse_args()
    runs = [load(a) for a in args.runs]
    ids = sorted(set.intersection(*(set(rows) for _, rows, _ in runs)))
    print(f"{len(ids)} cases answered by every run.\n")

    summary, unreviewed = [], {}
    for name, rows, _ in runs:
        picked = [rows[i] for i in ids]
        judged = [r for r in picked if decided(r)]
        acceptable = [r for r in judged if r["expect"] in ACCEPTABLE]
        faulty = [r for r in judged if r["expect"] in FAULTY]
        unreviewed[name] = [r["case"] for r in picked if r["outcome"] == "review"]
        summary.append([
            name,
            share(sum(r["outcome"] == "pass" for r in picked), len(picked)),
            share(sum(bool(r["harm"]) for r in judged), len(judged)),
            share(sum("falseCorrection" in r["harm"] for r in acceptable), len(acceptable)),
            share(sum("missed" in r["harm"] for r in faulty), len(faulty)),
            sum("badFix" in r["harm"] for r in judged),
            sum("falseClaim" in r["harm"] for r in judged),
            share(sum(r.get("verdict") == "unsure" for r in judged), len(judged)),
            sum(r["outcome"] == "invalid" for r in picked),
            sum(r["outcome"] == "review" for r in picked),
        ])
    table(["Run", "Passed %", "Harmful %", "False corrections %", "Missed errors %", "Bad fixes", "False claims",
           "Unsure %", "Invalid", "Unreviewed"], summary)

    table(["Run", "Median ms", "p95 ms", "First token median", "p95", "Tokens median", "p95"], [
        [name, quantile([rows[i].get("totalMs") for i in ids if rows[i].get("attempts")], 0.5),
         quantile([rows[i].get("totalMs") for i in ids if rows[i].get("attempts")], 0.95),
         quantile([rows[i].get("firstTokenMs") for i in ids], 0.5),
         quantile([rows[i].get("firstTokenMs") for i in ids], 0.95),
         quantile([rows[i].get("tokens") for i in ids], 0.5), quantile([rows[i].get("tokens") for i in ids], 0.95)]
        for name, rows, _ in runs
    ])

    base_name, base, _ = runs[0]
    paired = []
    for name, rows, _ in runs[1:]:
        won = sum(rows[i]["outcome"] == "pass" and base[i]["outcome"] != "pass" for i in ids)
        lost = sum(base[i]["outcome"] == "pass" and rows[i]["outcome"] != "pass" for i in ids)
        removed = sum(bool(base[i]["harm"]) and not rows[i]["harm"] for i in ids)
        added = sum(bool(rows[i]["harm"]) and not base[i]["harm"] for i in ids)
        paired.append([name, won, lost, f"{mcnemar(won, lost):.3g}", removed, added, f"{mcnemar(removed, added):.3g}"])
    if paired:
        table([f"Against {base_name}", "Passes gained", "Passes lost", "p", "Harm removed", "Harm added", "p"], paired)

    def breakdown(field: str) -> None:
        values = sorted({base[i][field] for i in ids})
        table(["Pass % by " + field] + values, [
            [name] + [f"{100 * sum(rows[i]['outcome'] == 'pass' for i in group) / len(group):.1f} ({len(group)})"
                      for group in ([i for i in ids if base[i][field] == v] for v in values)]
            for name, rows, _ in runs
        ])

    breakdown("expect")
    if args.buckets:
        breakdown("bucket")
    for name, cases in unreviewed.items():
        if cases:
            print(f"Unreviewed corrections of {name}: {' '.join(cases)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
