#!/usr/bin/env python3
"""Turn the pinned Open English WordNet release into an optional reference package.

    python3 dataset-builder/export_oewn_pack.py --out ~/oewn-reference.lexpack

The package is a separately licensed supplement (CC BY 4.0 with the WordNet 3.1 notice) for looking words
up: entries are marked raw, have no questions and never enter lessons. It is never bundled in the app.
"""

from __future__ import annotations

import argparse
import collections
import json
import pathlib
import re
import sys
import unicodedata

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from vsbuild import lexpack, oewn  # noqa: E402

PACKAGE_ID = "5b0e2c4d-8f7a-4e16-9b3a-2d6c1f9e7a50"
TITLE = "Open English WordNet 2025 (reference)"
# The app refuses markup, control characters and direction overrides in any text field.
_MARKUP = re.compile(r"</?[A-Za-z][^<>]{0,200}>|<!--|<!DOCTYPE|javascript:", re.IGNORECASE)
_OVERRIDES = {chr(c) for c in (*range(0x202A, 0x202F), *range(0x2066, 0x206A))}


def _clean(text: str) -> str | None:
    text = " ".join(unicodedata.normalize("NFC", text).split())
    if not text or _MARKUP.search(text) or any(c in _OVERRIDES or unicodedata.category(c) == "Cc" for c in text):
        return None
    return text


def record(meaning: oewn.Meaning) -> dict | None:
    """One entries.jsonl record, or None when the app would refuse it."""
    lemma, definition = _clean(meaning.lemma), _clean(meaning.definition)
    if lemma is None or definition is None or len(lemma) > 120 or len(definition) > 1000:
        return None
    examples = []
    for example in meaning.examples:
        text = _clean(example)
        if text and len(text) <= 1000 and oewn.uses_word(text, meaning) and len(examples) < 5:
            examples.append({"role": "study", "text": text})
    forms = [f for f in (_clean(f) for f in meaning.forms) if f and len(f) <= 120]
    return {
        "schema": 1,
        "sense_id": meaning.sense_id,
        "lexeme_id": f"{'_'.join(lemma.lower().split())}.{meaning.pos}",
        "revision": 1,
        "lemma": lemma,
        "kind": "phrase" if " " in lemma else "word",
        "pos": meaning.pos,
        "definition": definition,
        "forms": forms[:60],
        "examples": examples,
        "provenance": [{"source": "oewn-2025", "field": "definition"}, {"source": "oewn-2025", "field": "examples"}],
        "quality": "raw",
    }


def sources(accessed: str) -> list[dict]:
    return [
        {
            "id": "oewn-2025",
            "title": "Open English WordNet 2025",
            "license": "CC-BY-4.0",
            "classification": "separate licensed supplement",
            "url": "https://github.com/globalwordnet/english-wordnet",
            "revision": "2025",
            "accessed": accessed,
            "attribution": "Open English WordNet 2025 by the Open English WordNet Team, derived from Princeton "
                           "WordNet. CC BY 4.0, https://creativecommons.org/licenses/by/4.0/",
            "license_file": "LICENSES/LICENSE.md",
            "changes": "Converted to one record per word and meaning with the synset definition and up to five "
                       "examples that use the word. Relations, pronunciations and other fields are omitted.",
        },
        {
            "id": "wordnet-3.1",
            "title": "Princeton WordNet 3.1",
            "license": "WordNet-3.1",
            "classification": "separate licensed supplement",
            "url": "https://wordnet.princeton.edu/",
            "revision": "3.1",
            "attribution": "WordNet 3.1 Copyright 2011 by Princeton University. All rights reserved.",
            "license_file": "LICENSES/WNDB_License.txt",
            "changes": "Included through Open English WordNet.",
        },
    ]


def export(download: pathlib.Path, out: pathlib.Path, *, limit: int | None = None, skip_capitalised: bool = False,
           pinned: dict[str, str] | None = None) -> dict:
    pinned = pinned or oewn.pins()
    meanings = oewn.load(oewn.read_verified(download, oewn.ARCHIVE, pinned))
    licences = {f"LICENSES/{name}": oewn.read_verified(download, name, pinned) for name in oewn.LICENCES}
    records, skipped = [], collections.Counter()
    for meaning in meanings:
        if skip_capitalised and meaning.lemma != meaning.lemma.lower():
            skipped["capitalised"] += 1
            continue
        built = record(meaning)
        if built is None:
            skipped["unsafe or too long"] += 1
            continue
        records.append(built)
        if limit is not None and len(records) >= limit:
            break
    if not records:
        raise oewn.OewnError("nothing to export")

    # Different options give different content, so they must not share a revision.
    revision = "2025.0" + ("-nocaps" if skip_capitalised else "") + (f"-first{limit}" if limit is not None else "")
    package = {"package_id": PACKAGE_ID, "revision": revision, "title": TITLE, "locale": "en",
               "rights_record": "oewn-2025"}
    lexpack.write_pack(out, package=package, entries=records, exercises=[], collections=[],
                       sources=sources(oewn.source_record()["accessed"]), licenses=licences)
    problems = lexpack.check(out)
    if problems:
        out.unlink()
        raise oewn.OewnError("\n".join(problems[:20]))
    return {"package": str(out), "revision": revision, "entries": len(records), "skipped": dict(skipped),
            "bytes": out.stat().st_size}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--download", type=pathlib.Path, default=oewn.DEFAULT_DOWNLOAD)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--limit", type=int, help="only the first N meanings, for trials")
    parser.add_argument("--skip-capitalised", action="store_true", help="leave out names, acronyms and taxa")
    args = parser.parse_args()
    out = args.out.expanduser().resolve()
    if out.is_relative_to(ROOT.parent):
        print("error: write the package outside the repository; it is a separately licensed supplement", file=sys.stderr)
        return 1
    try:
        report = export(args.download, out, limit=args.limit, skip_capitalised=args.skip_capitalised)
    except (oewn.OewnError, OSError, KeyError, ValueError) as problem:
        print(f"error: {problem}", file=sys.stderr)
        return 1
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
