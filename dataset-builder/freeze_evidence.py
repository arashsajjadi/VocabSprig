#!/usr/bin/env python3
"""Freeze the third-party evidence the build needs into evidence/, so building stays offline.

    python3 -I dataset-builder/freeze_evidence.py --cmudict cmudict.dict
    python3 -I dataset-builder/freeze_evidence.py --cmudict cmudict.dict --pseudoword-candidates 400

Run it after adding or changing entries. CMUdict: https://github.com/cmusphinx/cmudict (BSD-2-Clause).
Frequencies come from the Google Books 1-grams (CC BY 3.0), summed by count_ngrams.py, and OpenSubtitles 2018
counts (CC BY-SA 4.0); see sources/registry.json for the exact files.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import pathlib
import random
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

import candidates  # noqa: E402
from vsbuild import content  # noqa: E402
from vsbuild.speech_lexicon import Derivations  # noqa: E402
from vsbuild.text import lookup_key, tokens  # noqa: E402

# Words as spoken aloud: letters with inner apostrophes, so "café" and "children's" stay whole.
SPOKEN = re.compile(r"[^\W\d_]+(?:['’][^\W\d_]+)*")

CMUDICT_REVISION = "74790861f652b15e4ac49015a90074ad62a27690"
ONSETS = "b bl br d dr f fl fr g gl gr k kl kr m n p pl pr s sl sm sn sp st str t tr th v w ch sh".split()
VOWELS = "a e i o u a e i o u ai ee oa".split()
MIDDLES = "b d f g l m n p r s t v ck mp nd nt st rl rn".split()
CODAS = ["", "b", "d", "ft", "g", "l", "lk", "lt", "m", "mp", "n", "nd", "nk", "nt", "p", "rk", "rm",
         "rn", "rt", "sk", "sp", "st", "t", "ck"]
ENDINGS = ["", "", "", "er", "le", "ish", "ment", "ness", "ow", "y"]


def load_cmudict(path: pathlib.Path) -> dict[str, list[str]]:
    table: dict[str, list[str]] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.split("#")[0].strip()
        if not line:
            continue
        word, *phones = line.split()
        table.setdefault(re.sub(r"\(\d+\)$", "", word), []).append(" ".join(phones))
    return table


def words_needed() -> tuple[set[str], set[str]]:
    entries, errors = content.read_entries(ROOT / "content/entries")
    if errors:
        raise SystemExit("\n".join(errors))
    lemmas = {lookup_key(e.lemma) for e in entries}
    words = set()
    for lemma in lemmas:
        words.update(tokens(lemma.replace("-", " ")))
    for pair in json.loads((ROOT / "content/minimal_pairs.json").read_text()):
        words.update(pair)
    return words, {lemma for lemma in lemmas if " " not in lemma}


def spoken_words() -> set[str]:
    """Every word of the authored content, any of which a voice may be asked to say."""

    def strings(value):
        if isinstance(value, str):
            yield value
        elif isinstance(value, (list, dict)):
            for item in value.values() if isinstance(value, dict) else value:
                yield from strings(item)

    words: set[str] = set()
    for path in sorted((ROOT / "content").rglob("*.json*")):
        text = path.read_text(encoding="utf-8")
        lines = [text] if path.suffix != ".jsonl" else [
            l for l in text.splitlines() if l.strip() and not l.startswith("//")]  # As content.py reads them.
        for line in lines:
            for value in strings(json.loads(line)):
                plain = value.replace("{", "").replace("}", "")  # "{busker}'s" is one word.
                words.update(lookup_key(w) for w in SPOKEN.findall(plain))
    return words


def pseudoword_candidates(count: int, cmudict: dict, subtitles: dict) -> list[str]:
    rng = random.Random("vocabsprig-pseudowords-1")
    found: list[str] = []
    while len(found) < count:
        first = rng.choice(ONSETS) + rng.choice(VOWELS) + rng.choice(MIDDLES)
        word = first + rng.choice(["", rng.choice(VOWELS) + rng.choice(CODAS)]) + rng.choice(ENDINGS)
        if not 5 <= len(word) <= 9 or re.search(r"(.)\1\1|[aeiou]{3}", word):
            continue
        if word in cmudict or word in subtitles or word in found:
            continue
        found.append(word)
    return found


def lemma_forms() -> dict[str, set[str]]:
    """Each single-word lemma with every listed form, so frequency counts the word, not one spelling."""
    entries, errors = content.read_entries(ROOT / "content/entries")
    if errors:
        raise SystemExit("\n".join(errors))
    found: dict[str, set[str]] = {}
    for entry in entries:
        lemma = lookup_key(entry.lemma)
        if " " not in lemma:
            found.setdefault(lemma, {lemma}).update(
                lookup_key(f) for f in [*entry.forms, *entry.variants] if " " not in f)
    return found


def frequencies(books_folder: pathlib.Path, forms: dict[str, set[str]]) -> list[list[str]]:
    wanted = set().union(*forms.values())
    books, size = candidates.books_counts(books_folder, wanted)
    subtitles, subtitle_size = candidates.subtitle_counts()
    rows = []
    for lemma, spellings in sorted(forms.items()):
        written = sum(books.get(s, 0) for s in spellings)
        spoken = sum(subtitles.get(s, 0) for s in spellings)
        values = [math.log10(n / total * 1e9) if n else None
                  for n, total in ((written, size), (spoken, subtitle_size))]
        known = [v for v in values if v is not None]
        if known:
            rows.append([lemma, f"{sum(known) / len(known):.2f}",
                         *("" if v is None else f"{v:.2f}" for v in values)])
    return rows


def write_tsv(path: pathlib.Path, header: list[str], rows: list[list[str]]) -> None:
    path.parent.mkdir(exist_ok=True)
    text = "".join(f"# {line}\n" for line in header) + "".join("\t".join(r) + "\n" for r in rows)
    path.write_text(text, encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--cmudict", type=pathlib.Path, required=True)
    parser.add_argument("--pseudoword-candidates", type=int, default=0)
    parser.add_argument("--books", type=pathlib.Path, default=candidates.CACHE / "google-books-20200217")
    args = parser.parse_args()

    cmudict = load_cmudict(args.cmudict)
    if args.pseudoword_candidates:
        subtitles, _ = candidates.subtitle_counts()
        print("\n".join(pseudoword_candidates(args.pseudoword_candidates, cmudict, subtitles)))
        return 0
    words, _ = words_needed()
    digest = hashlib.sha256(args.cmudict.read_bytes()).hexdigest()
    write_tsv(ROOT / "evidence/pronunciations.tsv", [
        f"CMUdict {CMUDICT_REVISION} sha256 {digest}",
        "Copyright (C) 1993-2015 Carnegie Mellon University. BSD-2-Clause, see THIRD_PARTY_NOTICES.md",
        "word<TAB>ARPAbet variant...",
    ], [[w, *cmudict[w]] for w in sorted(words) if w in cmudict])
    write_tsv(ROOT / "evidence/frequency.tsv", [
        "Zipf frequency (log10 per billion words) of each lemma with its forms: the mean of Google Books",
        "1-grams 2000-2019 (version 20200217, CC BY 3.0) and OpenSubtitles 2018 (FrequencyWords, CC BY-SA 4.0).",
        "lemma<TAB>zipf<TAB>books<TAB>subtitles",
    ], frequencies(args.books, lemma_forms()))
    missing = sorted(w for w in words if w not in cmudict)
    print(f"{len(words)} words, {len(missing)} without pronunciation: {missing[:20]}")

    write_tsv(ROOT / "evidence/cmudict-voice.tsv", [
        f"First pronunciation of every word in CMUdict {CMUDICT_REVISION}, for the embedded voice",
        "Copyright (C) 1993-2015 Carnegie Mellon University. BSD-2-Clause, see THIRD_PARTY_NOTICES.md",
        "word<TAB>ARPAbet",
    ], [[w, cmudict[w][0]] for w in sorted(cmudict)])

    derivations = Derivations(cmudict)
    spoken = {w: derivations.pronounce(w) for w in sorted(spoken_words())}
    write_tsv(ROOT / "evidence/speech.tsv", [
        f"Lesson words that CMUdict {CMUDICT_REVISION} does not list as written, for the embedded voice",
        "Copyright (C) 1993-2015 Carnegie Mellon University. BSD-2-Clause, see THIRD_PARTY_NOTICES.md",
        "word<TAB>ARPAbet<TAB>how it was found",
    ], [[w, *found] for w, found in spoken.items() if found and found[1] != "cmudict"])
    unknown = [w for w, found in spoken.items() if not found]
    print(f"{len(spoken)} spoken words, {len(unknown)} unknown: {unknown[:40]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
