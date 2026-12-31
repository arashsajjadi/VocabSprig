#!/usr/bin/env python3
"""Generate FSRS-6 reference vectors for the Kotlin scheduler tests.

Requires the two official implementations (pinned versions are recorded in the output):
    pip install fsrs==6.3.5 fsrs-rs-python==0.9.3
Usage:
    python3 tools/fsrs-reference/generate_vectors.py android/app/src/test/resources/fsrs/reference_vectors.json

Settings match the app: default FSRS-6 weights, no learning or relearning steps, no fuzz.
Elapsed time is given in whole days, which is how both references interpret it.
"""

from __future__ import annotations

import json
import random
import sys
from datetime import datetime, timedelta, timezone
from importlib.metadata import version

import fsrs_rs_python as rs
from fsrs import Card, Rating, Scheduler
from fsrs.scheduler import DEFAULT_PARAMETERS

SEED = 20261231
RS_NAMES = {1: "again", 2: "hard", 3: "good", 4: "easy"}


def scripted() -> list[tuple[str, float, list[tuple[int, int]]]]:
    """(name, desired_retention, [(rating, elapsed_days)]) with hand-picked edge cases."""
    cases = [
        (f"first_{RS_NAMES[r]}_then_good", 0.9, [(r, 0), (3, 3), (3, 8), (3, 21)]) for r in range(1, 5)
    ]
    cases += [
        ("same_day_all_grades", 0.9, [(3, 0), (1, 0), (2, 0), (3, 0), (4, 0)]),
        ("lapse_and_recovery", 0.9, [(3, 0), (3, 2), (3, 11), (1, 40), (3, 1), (3, 4), (4, 9)]),
        ("repeated_lapses", 0.9, [(1, 0), (1, 1), (1, 1), (3, 1), (1, 3), (3, 2)]),
        ("very_long_gap", 0.9, [(3, 0), (3, 400), (3, 4000), (1, 3650), (3, 1)]),
        ("retention_low", 0.8, [(3, 0), (3, 5), (2, 20), (3, 60)]),
        ("retention_high", 0.97, [(3, 0), (3, 1), (4, 3), (3, 7)]),
        ("overdue_easy_chain", 0.9, [(4, 0), (4, 30), (4, 200), (4, 1500), (4, 9000)]),
    ]
    return cases


def randomised() -> list[tuple[str, float, list[tuple[int, int]]]]:
    rng = random.Random(SEED)
    cases = []
    for index in range(40):
        reviews = []
        for step in range(rng.randint(3, 12)):
            elapsed = 0 if step == 0 else rng.choice([0, 1, 1, 2, 3, 5, 8, 13, 30, 90, 365])
            reviews.append((rng.choices([1, 2, 3, 4], weights=[2, 2, 5, 1])[0], elapsed))
        cases.append((f"random_{index:02d}", rng.choice([0.85, 0.9, 0.9, 0.95]), reviews))
    return cases


def py_states(retention: float, reviews: list[tuple[int, int]]) -> list[dict]:
    scheduler = Scheduler(
        desired_retention=retention, learning_steps=(), relearning_steps=(), enable_fuzzing=False
    )
    card, when, out = Card(), datetime(2026, 1, 1, 12, tzinfo=timezone.utc), []
    for rating, elapsed in reviews:
        when += timedelta(days=elapsed)
        card, _ = scheduler.review_card(card, Rating(rating), review_datetime=when)
        out.append(
            {
                "stability": card.stability,
                "difficulty": card.difficulty,
                "interval": (card.due - card.last_review).days,
            }
        )
    return out


def rs_states(retention: float, reviews: list[tuple[int, int]]) -> list[dict]:
    model = rs.FSRS(parameters=rs.DEFAULT_PARAMETERS)
    memory, out = None, []
    for rating, elapsed in reviews:
        state = getattr(model.next_states(memory, retention, elapsed), RS_NAMES[rating])
        memory = state.memory
        out.append(
            {"stability": memory.stability, "difficulty": memory.difficulty, "interval": state.interval}
        )
    return out


def main() -> None:
    target = sys.argv[1]
    sequences = []
    for name, retention, reviews in scripted() + randomised():
        py, other = py_states(retention, reviews), rs_states(retention, reviews)
        sequences.append(
            {
                "name": name,
                "desired_retention": retention,
                "reviews": [
                    {"rating": r, "elapsed_days": e, "py": p, "rs": o}
                    for (r, e), p, o in zip(reviews, py, other)
                ],
            }
        )
    document = {
        "references": {"py-fsrs": version("fsrs"), "fsrs-rs-python": version("fsrs-rs-python")},
        "weights": list(DEFAULT_PARAMETERS),
        "sequences": sequences,
    }
    with open(target, "w", encoding="utf-8") as handle:
        json.dump(document, handle, separators=(",", ":"))
        handle.write("\n")
    print(f"{len(sequences)} sequences, {sum(len(s['reviews']) for s in sequences)} reviews -> {target}")


if __name__ == "__main__":
    main()
