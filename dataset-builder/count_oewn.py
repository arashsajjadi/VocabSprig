#!/usr/bin/env python3
"""Count the raw candidates Open English WordNet 2025 offers, and write docs/OEWN_CANDIDATES.md.

    python3 dataset-builder/count_oewn.py --out docs/OEWN_CANDIDATES.md

Needs the files pinned in sources/registry.json in ~/.cache/vocabsprig/sources/oewn-2025/download (or
--download). Raw candidates are records before any screening; none of them is eligible for lessons.
"""

from __future__ import annotations

import argparse
import collections
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from vsbuild import content, oewn  # noqa: E402
from vsbuild.text import lookup_key  # noqa: E402

CURRICULUM = ROOT / "content/entries"
WORDNET_CLASSES = set(oewn.POS.values())


def count(meanings: list[oewn.Meaning], curriculum: set[tuple[str, str]]) -> dict:
    units = {(m.lemma, m.pos) for m in meanings}
    lemmas = {m.lemma for m in meanings}
    keys = {(lookup_key(m.lemma), m.pos) for m in meanings}
    # WordNet has no separate class for phrasal verbs, so they are compared as verbs.
    wanted = {(lemma, "verb" if pos == "phrasal verb" else pos) for lemma, pos in curriculum}
    return {
        "synsets": len({m.synset for m in meanings}),
        "meanings": len(meanings),
        "lemmas": len(lemmas),
        "units": len(units),
        "multiword": sum(1 for lemma in lemmas if " " in lemma),
        "capitalised": sum(1 for lemma in lemmas if lemma != lemma.lower()),
        "with_example": sum(1 for m in meanings if any(oewn.uses_word(e, m) for e in m.examples)),
        "by_pos": dict(sorted(collections.Counter(m.pos for m in meanings).items())),
        "units_by_pos": dict(sorted(collections.Counter(pos for _, pos in units).items())),
        "curriculum": len(wanted),
        "curriculum_found": len(wanted & keys),
        "curriculum_other_classes": sum(1 for _, pos in wanted if pos not in WORDNET_CLASSES),
        "units_not_in_curriculum": len(keys - wanted),
    }


def curriculum_units() -> set[tuple[str, str]]:
    entries, errors = content.read_entries(CURRICULUM)
    if errors:
        raise oewn.OewnError("\n".join(errors[:20]))
    return {(lookup_key(e.lemma), e.pos) for e in entries}


def report(numbers: dict, record: dict) -> str:
    def n(value: int) -> str:
        return f"{value:,}"

    pos_rows = "\n".join(
        f"| {pos} | {n(numbers['units_by_pos'].get(pos, 0))} | {n(count_)} |" for pos, count_ in numbers["by_pos"].items()
    )
    files = "\n".join(f"| `{f['name']}` | {n(f['bytes'])} | `{f['sha256']}` |" for f in record["files"])
    return f"""# Open English WordNet {record['revision']}: raw candidates

Counted by `python3 dataset-builder/count_oewn.py` from the pinned download (accessed {record['accessed']}).
Licence: {record['license']}, derived from Princeton WordNet (WordNet 3.1 licence).

These are **raw candidates**: records before any screening. None of them is eligible for lessons, because
the data has no learner definitions, checked examples, questions or held-out sentences. The app's eligible
words come only from the authored curriculum and checked packages.

| Measure | Count |
|---|---:|
| Meanings (one word in one sense) | {n(numbers['meanings'])} |
| Lexical units (word and part of speech) | {n(numbers['units'])} |
| Written forms (lemmas) | {n(numbers['lemmas'])} |
| Meaning groups (synsets) | {n(numbers['synsets'])} |
| Multiword lemmas | {n(numbers['multiword'])} |
| Capitalised lemmas (names, acronyms, taxa) | {n(numbers['capitalised'])} |
| Meanings with an example that uses the word | {n(numbers['with_example'])} |

| Part of speech | Lexical units | Meanings |
|---|---:|---:|
{pos_rows}

Against the curriculum (same word and part of speech, phrasal verbs compared as verbs):
{n(numbers['curriculum_found'])} of {n(numbers['curriculum'])} curriculum units appear in the release.
{n(numbers['curriculum_other_classes'])} of the rest are idioms, prepositions and other classes WordNet does not record.
{n(numbers['units_not_in_curriculum'])} units in the release are not in the curriculum.

The release offers far more raw candidates than the curriculum uses. Turning any of them into course words
still needs the whole pipeline: a clear learner definition, a verified example, questions with a single
correct answer and separate later-check sentences.

## Reference package

`dataset-builder/export_oewn_pack.py` turns the release into an optional, separately licensed
`.lexpack` for looking words up. Its entries are marked raw, have no questions and are never used in
lessons. It is not bundled in the app and must not be committed; see [LEXPACK.md](LEXPACK.md).

## Pinned files

Download from the URLs in `dataset-builder/sources/registry.json` into
`~/.cache/vocabsprig/sources/oewn-2025/download/`.

| File | Bytes | SHA-256 |
|---|---:|---|
{files}
"""


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--download", type=pathlib.Path, default=oewn.DEFAULT_DOWNLOAD)
    parser.add_argument("--out", type=pathlib.Path, help="write the report here instead of printing it")
    args = parser.parse_args()
    try:
        record = oewn.source_record()
        meanings = oewn.load(oewn.read_verified(args.download, oewn.ARCHIVE, oewn.pins()))
        text = report(count(meanings, curriculum_units()), record)
    except (oewn.OewnError, OSError, KeyError, ValueError) as problem:
        print(f"error: {problem}", file=sys.stderr)
        return 1
    if args.out:
        args.out.write_text(text, encoding="utf-8")
    else:
        print(text, end="")
    return 0


if __name__ == "__main__":
    sys.exit(main())
