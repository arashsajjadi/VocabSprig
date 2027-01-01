#!/usr/bin/env python3
"""Choose which candidates to write lessons for, for intermediate and advanced learners.

    python3 -I dataset-builder/expand/select_words.py --out ~/.cache/vocabsprig/expand/selection.jsonl

Elementary words are left to placement and reference: CEFR-J A1 and A2 (and other parts of speech of such
words without a level of their own), the first thousand of the New General Service List, the commonest
spoken words, and anything as frequent as Zipf 5.3. Participle adjectives and plural-only forms of other
words are left out of the general tier. Tiers, in order:
academic and advanced lists, general and workplace lists, phrasal verbs, then other mid-frequency words
with an example. Within a tier, words nearest Zipf 4.0 (common enough to be useful, rare enough to be
new) come first; phrasal verbs with more meanings come first. Each choice carries its WordNet senses.
"""

from __future__ import annotations

import argparse
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import candidates  # noqa: E402
from vsbuild import content  # noqa: E402
from vsbuild.text import lookup_key  # noqa: E402

OPEN_CLASSES = {"noun", "verb", "adjective", "adverb"}
TOO_COMMON = 5.3
TOO_RARE = 3.0  # Unless a learner list names the word.
SWEET_SPOT = 4.0
MAX_SENSES = 8


def elementary(unit: candidates.Unit, starters: set[str]) -> bool:
    if unit.cefr in ("A1", "A2") or (unit.cefr is None and unit.lemma in starters):
        return True
    if 0 < unit.sources.get("ngsl", 0) <= 1000 or 0 < unit.sources.get("ngsl_spoken", 0) <= 500:
        return True
    return unit.zipf is not None and unit.zipf >= TOO_COMMON


def derived(unit: candidates.Unit, verbs: set[str], nouns: set[str]) -> bool:
    """An adjective such as "opened" or a plural such as "shoes", taught with its base word instead."""
    w = unit.lemma
    if unit.pos == "adjective" and w.endswith("ed"):
        return w[:-1] in verbs or w[:-2] in verbs or (len(w) > 4 and w[-3] == w[-4] and w[:-3] in verbs)
    return unit.pos == "noun" and w.endswith("s") and (w[:-1] in nouns or w[:-2] in nouns)


def tier(unit: candidates.Unit, heads: dict[str, float]) -> str | None:
    lists = unit.sources
    if unit.phrasal:
        return "C" if any(s.examples for s in unit.senses) and heads.get(unit.lemma.split()[0], 0) >= 4.0 else None
    if unit.multiword:
        return None
    if "nawl" in lists or "octanove" in lists:
        return "A"
    if {"ngsl", "bsl", "tsl", "ngsl_spoken"} & set(lists):
        return "B"
    mid = unit.zipf is not None and TOO_RARE <= unit.zipf <= 4.6
    return "D" if mid and any(s.examples for s in unit.senses) else None


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--books", type=pathlib.Path, default=candidates.CACHE / "google-books-20200217")
    args = parser.parse_args()

    units, _ = candidates.wordnet()
    candidates.word_lists(units)
    curriculum, errors = content.read_entries(ROOT / "content/entries")
    if errors:
        raise SystemExit("\n".join(errors))
    # Words written by hand are taken; earlier generated files (70-) are chosen again, so reruns agree.
    taken = {
        (lookup_key(e.lemma), "verb" if e.pos == "phrasal verb" else e.pos)
        for e in curriculum if not e.origin.startswith("70-")
    }
    candidates.measure(units, args.books)
    kept, _ = candidates.clean(units)

    heads = {u.lemma: u.zipf or 0 for u in kept if u.pos == "verb" and not u.multiword}
    nouns = {u.lemma for u in kept if u.pos == "noun"}
    starters = {u.lemma for u in kept if u.cefr in ("A1", "A2")}
    chosen = []
    for unit in kept:
        if unit.pos not in OPEN_CLASSES or not unit.senses or unit.lemma != unit.lemma.lower():
            continue
        if elementary(unit, starters):
            continue
        if (lookup_key(unit.lemma), unit.pos) in taken:
            continue
        found = tier(unit, heads)
        if found is None or (found == "D" and derived(unit, set(heads), nouns)):
            continue
        if found == "C":
            rank = (-len(unit.senses), -heads.get(unit.lemma.split()[0], 0))
        else:
            rank = (abs((unit.zipf or TOO_RARE) - SWEET_SPOT), 0)
        chosen.append((found, rank, unit.lemma, unit.pos, unit))
    chosen.sort(key=lambda c: c[:4])

    args.out.parent.mkdir(parents=True, exist_ok=True)
    counts: dict[str, int] = {}
    with args.out.open("w", encoding="utf-8") as out:
        for found, _, lemma, pos, unit in chosen:
            counts[found] = counts.get(found, 0) + 1
            out.write(json.dumps({
                "id": f"{lookup_key(lemma).replace(' ', '_')}.{'phrasal_verb' if unit.phrasal else pos}",
                "lemma": lemma,
                "pos": "phrasal verb" if unit.phrasal else pos,
                "tier": found,
                "zipf": None if unit.zipf is None else round(unit.zipf, 2),
                "cefr": unit.cefr if unit.cefr in ("B1", "B2", "C1", "C2") else None,
                "lists": {k: v for k, v in sorted(unit.sources.items()) if k != "cefrj"},
                "variants": sorted(unit.variants),
                "forms": sorted(unit.forms),
                "senses": [
                    {"definition": s.definition, "example": s.examples[0] if s.examples else None, "usage": list(s.usage)}
                    for s in unit.senses[:MAX_SENSES]
                ],
            }, ensure_ascii=False) + "\n")
    print(json.dumps({"selected": sum(counts.values()), "byTier": counts}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
