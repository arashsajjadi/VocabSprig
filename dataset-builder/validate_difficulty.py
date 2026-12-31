#!/usr/bin/env python3
"""Checks the frequency measure behind the difficulty bands against human-assigned CEFR levels.

Uses the CEFR-J 1.5 (A1-B2) and Octanove 1.0 (C1-C2) vocabulary profiles, and computes each single-word
lemma's frequency the way the build's evidence does (freeze_evidence.frequencies). Needs the source cache that
candidates.py uses. The result is written up in docs/difficulty.md.
"""

from __future__ import annotations

import argparse
import math
import pathlib
import random
import sys

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

import candidates  # noqa: E402
import freeze_evidence  # noqa: E402
from build import BANDS  # noqa: E402

LEVELS = ("A1", "A2", "B1", "B2", "C1", "C2")


def ranks(values: list[float]) -> list[float]:
    """Average ranks, so ties count equally."""
    order = sorted(range(len(values)), key=values.__getitem__)
    result = [0.0] * len(values)
    start = 0
    while start < len(order):
        end = start
        while end + 1 < len(order) and values[order[end + 1]] == values[order[start]]:
            end += 1
        for i in order[start:end + 1]:
            result[i] = (start + end) / 2 + 1
        start = end + 1
    return result


def spearman(a: list[float], b: list[float]) -> float:
    ra, rb = ranks(a), ranks(b)
    ma, mb = sum(ra) / len(ra), sum(rb) / len(rb)
    cov = sum((x - ma) * (y - mb) for x, y in zip(ra, rb))
    return cov / (sum((x - ma) ** 2 for x in ra) * sum((y - mb) ** 2 for y in rb)) ** 0.5


def solve(a: list[list[float]], b: list[float]) -> list[float]:
    """Gauss-Jordan elimination with partial pivoting."""
    m = [row[:] + [b[i]] for i, row in enumerate(a)]
    for c in range(len(b)):
        pivot = max(range(c, len(b)), key=lambda r: abs(m[r][c]))
        m[c], m[pivot] = m[pivot], m[c]
        for r in range(len(b)):
            if r != c:
                factor = m[r][c] / m[c][c]
                m[r] = [x - factor * y for x, y in zip(m[r], m[c])]
    return [m[i][-1] / m[i][i] for i in range(len(b))]


def cross_validated(features: list[list[float]], target: list[int], folds: int = 5) -> float:
    """Mean held-out Spearman of a least-squares fit, so an added predictor must earn its place."""
    order = list(range(len(target)))
    random.Random(7).shuffle(order)
    scores = []
    for k in range(folds):
        held = order[k::folds]
        train = [i for i in order if i not in set(held)]
        width = len(features[0])
        normal = [[sum(features[i][r] * features[i][c] for i in train) for c in range(width)] for r in range(width)]
        weights = solve(normal, [sum(features[i][r] * target[i] for i in train) for r in range(width)])
        scores.append(spearman([sum(w * x for w, x in zip(weights, features[i])) for i in held],
                               [target[i] for i in held]))
    return sum(scores) / folds


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--books", type=pathlib.Path, default=candidates.CACHE / "google-books-20200217")
    args = parser.parse_args()

    units, _ = candidates.wordnet()
    candidates.word_lists(units)
    levels: dict[str, int] = {}
    forms: dict[str, set[str]] = {}
    senses: dict[str, int] = {}
    for unit in units.values():
        if unit.multiword or unit.cefr not in LEVELS:
            continue
        lemma = unit.lemma.lower()
        # A word is met first at its lowest level.
        levels[lemma] = min(levels.get(lemma, len(LEVELS)), LEVELS.index(unit.cefr) + 1)
        forms.setdefault(lemma, {lemma}).update(f.lower() for f in candidates.inflections(unit) if " " not in f)

    for unit in units.values():
        lemma = unit.lemma.lower()
        if lemma in levels:
            senses[lemma] = senses.get(lemma, 0) + len(unit.senses)

    rows = {r[0]: r for r in freeze_evidence.frequencies(args.books, forms)}
    words = [w for w, r in sorted(rows.items()) if r[2] and r[3]]
    measured = [(levels[w], float(rows[w][2]), float(rows[w][3]), float(rows[w][1])) for w in words]
    print(f"{len(levels)} single-word lemmas with a CEFR level; {len(measured)} with both frequencies")
    print()
    print("| Measure | Spearman, all | B2 and above |")
    print("|---|---|---|")
    upper = [m for m in measured if m[0] >= LEVELS.index("B2") + 1]
    for column, name in ((1, "Books"), (2, "Subtitles"), (3, "Mean of both")):
        print(f"| {name} | {spearman([-m[column] for m in measured], [m[0] for m in measured]):.3f} "
              f"| {spearman([-m[column] for m in upper], [m[0] for m in upper]):.3f} |")

    print()
    print("Least-squares combinations, mean held-out Spearman over five folds:")
    print()
    print("| Predictors | Spearman |")
    print("|---|---|")
    target = [m[0] for m in measured]
    for name, extra in (
        ("Subtitles", lambda w, m: []),
        ("Subtitles, books", lambda w, m: [m[1]]),
        ("Subtitles, number of WordNet senses (log)", lambda w, m: [math.log1p(senses.get(w, 0))]),
        ("Subtitles, word length", lambda w, m: [len(w)]),
        ("All of these", lambda w, m: [m[1], math.log1p(senses.get(w, 0)), len(w)]),
    ):
        features = [[1.0, m[2], *extra(w, m)] for w, m in zip(words, measured)]
        print(f"| {name} | {cross_validated(features, target):.3f} |")

    print()
    print(f"Bands from subtitle frequency (thresholds {', '.join(str(t) for t, _ in BANDS[:-1])}), "
          "against CEFR level (A1 = 1 to C2 = 6):")
    print()
    print("| Band | Words | Mean level | " + " | ".join(LEVELS) + " |")
    print("|---|---|---|" + "---|" * len(LEVELS))
    table: dict[int, list[int]] = {}
    for level, _, spoken, _ in measured:
        table.setdefault(next(b for t, b in BANDS if spoken >= t), []).append(level)
    for band, found in sorted(table.items()):
        shares = " | ".join(f"{100 * found.count(i + 1) / len(found):.0f}%" for i in range(len(LEVELS)))
        print(f"| {band} | {len(found)} | {sum(found) / len(found):.2f} | {shares} |")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
