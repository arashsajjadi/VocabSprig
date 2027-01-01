#!/usr/bin/env python3
"""Chooses the nested screening sets from a baseline's results on v2 and test.

    python3 -I tools/tutor-eval/screen_cases.py OUT_DIR BASELINE_RUN...

Writes stage1.txt, stage2.txt and stage3.txt (each contains the one before) to OUT_DIR. Stage 1 takes a
quota of each kind of failure, harmful feedback first, and successes of every kind; stage 2 adds all other
failures and more successes; stage 3 adds a random part of the rest. The holdout set never enters.
"""

from __future__ import annotations

import collections
import json
import pathlib
import random
import sys

SEED = 20261231
# Stage 1 failures by what the learner would have been told; a short category passes its places on in this order.
QUOTAS = {"falseCorrection": 17, "badFix": 7, "missed": 35, "invalid": 12, "abstain": 10, "fail": 14}
SUCCESSES = 55
SIZES = {"stage2": 450, "stage3": 850}


def category(row: dict) -> str:
    return next((h for h in ("falseCorrection", "badFix", "missed", "falseClaim") if h in row.get("harm", [])),
                row["outcome"])


def in_turn(rows: list[dict], count: int, rng: random.Random) -> list[str]:
    """One case of each expectation in turn, so rare kinds are covered fully."""
    groups = collections.defaultdict(list)
    for row in rows:
        groups[row["expect"]].append(row["case"])
    queues = [rng.sample(sorted(groups[key]), len(groups[key])) for key in sorted(groups)]
    picked: list[str] = []
    while len(picked) < count and any(queues):
        for queue in queues:
            if queue and len(picked) < count:
                picked.append(queue.pop())
    return picked


def main() -> int:
    out = pathlib.Path(sys.argv[1])
    rows = {}
    for run in sys.argv[2:]:
        for line in (pathlib.Path(run) / "scored.jsonl").read_text().splitlines():
            row = json.loads(line)
            if not row["case"].startswith(("v2-", "test-")):
                raise SystemExit(f"not a screening case: {row['case']}")
            rows[row["case"]] = row
    rng = random.Random(SEED)
    failures = [r for r in rows.values() if r["outcome"] != "pass"]
    successes = [r for r in rows.values() if r["outcome"] == "pass"]

    by_category = collections.defaultdict(list)
    for row in sorted(failures, key=lambda r: r["case"]):
        by_category[category(row)].append(row)
    first_failures: list[str] = []
    spare = 0
    for name, quota in QUOTAS.items():
        picked = in_turn(by_category.get(name, []), quota + spare, rng)
        spare += quota - len(picked)
        first_failures += picked
    first = first_failures + in_turn(successes, SUCCESSES, rng)
    chosen = set(first)
    second = first + [r["case"] for r in failures if r["case"] not in chosen]
    chosen = set(second)
    rest = sorted(r["case"] for r in successes if r["case"] not in chosen)
    rng.shuffle(rest)
    taken = SIZES["stage2"] - len(second)
    second += rest[:taken]
    third = second + rest[taken:][: SIZES["stage3"] - len(second)]

    out.mkdir(parents=True, exist_ok=True)
    for name, cases in (("stage1", first), ("stage2", second), ("stage3", third)):
        failed = sum(rows[c]["outcome"] != "pass" for c in cases)
        header = f"# {len(cases)} cases, {failed} the baseline got wrong (screen_cases.py, seed {SEED}).\n"
        (out / f"{name}.txt").write_text(header + "".join(f"{c}\n" for c in sorted(cases)))
        print(name, len(cases), "cases,", failed, "baseline failures")
    assert set(first) <= set(second) <= set(third) and len(third) == len(set(third))
    return 0


if __name__ == "__main__":
    sys.exit(main())
