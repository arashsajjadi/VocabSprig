#!/usr/bin/env python3
"""Build the raw vocabulary candidate inventory and its evidence from the pinned sources.

    python3 -I dataset-builder/candidates.py --out ~/.cache/vocabsprig/candidates

A candidate is a word or phrase with a part of speech. Raw candidates come from Open English WordNet 2025
and the word lists; each cleaning step is counted. Nothing here is a learning record: eligibility is
decided later, by the content gates. Writes candidates.tsv and inventory.json; see docs/VOCABULARY.md.
"""

from __future__ import annotations

import argparse
import collections
import csv
import hashlib
import io
import json
import math
import pathlib
import re
import sys
import zipfile
from dataclasses import dataclass, field

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from vsbuild import content, oewn  # noqa: E402
from vsbuild.text import lookup_key  # noqa: E402

CACHE = pathlib.Path.home() / ".cache/vocabsprig/sources"
TOKEN = re.compile(r"[a-z]+(?:[-'][a-z]+)*")
# Usage labels in WordNet that make a meaning unsuitable to teach.
EXCLUDED_USAGE = {"ethnic slur", "disparagement", "obscenity", "racism", "street name", "archaism"}
TAGGED = {"noun": "NOUN", "verb": "VERB", "adjective": "ADJ", "adverb": "ADV"}
PARTICLES = set(
    "about across after along apart around aside at away back by down for forward in into off on out over "
    "through to together under up upon with without ahead behind past round".split()
)
YEARS_OF_BOOKS = range(2000, 2020)
LISTS = {
    "ngsl": ("ngsl-1.2", "NGSL_12_stats.csv", "Lemma"),
    "nawl": ("nawl-1.2", "NAWL_12_stats.csv", "Word"),
    "tsl": ("tsl-1.2", "TSL_12_stats.csv", "Word"),
    "bsl": ("bsl-1.2", "BSL_120_stats.csv", "Word"),
    "ngsl_spoken": ("ngsl-spoken-1.2", "NGSL-Spoken_12_stats.csv", "Lemma"),
}


def registry() -> dict[str, dict]:
    data = json.loads((ROOT / "sources" / "registry.json").read_text(encoding="utf-8"))
    return {s["id"]: s for s in data["sources"]}


def verified(source: str, name: str, folder: pathlib.Path | None = None) -> bytes:
    """A downloaded file, only if it is the exact one recorded in sources/registry.json."""
    record = next(f for f in registry()[source]["files"] if f["name"] == name)
    path = (folder or CACHE / source / "download") / name
    data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != record["sha256"]:
        raise SystemExit(f"{path} does not match the recorded digest")
    return data


def decoded(data: bytes) -> str:
    """The lists come as UTF-8 or, for one, Windows-1252."""
    try:
        return data.decode("utf-8-sig")
    except UnicodeDecodeError:
        return data.decode("cp1252")


@dataclass
class Sense:
    definition: str
    examples: tuple[str, ...]
    usage: tuple[str, ...]
    synset: str


@dataclass
class Unit:
    lemma: str
    pos: str
    senses: list[Sense] = field(default_factory=list)
    forms: set[str] = field(default_factory=set)
    sources: dict[str, int] = field(default_factory=dict)  # list -> rank (0 where unranked)
    cefr: str | None = None
    variants: set[str] = field(default_factory=set)
    books: float | None = None
    subtitles: float | None = None

    @property
    def multiword(self) -> bool:
        return " " in self.lemma

    @property
    def phrasal(self) -> bool:
        words = self.lemma.split(" ")
        return self.pos == "verb" and len(words) in (2, 3) and all(w in PARTICLES for w in words[1:])

    @property
    def zipf(self) -> float | None:
        known = [z for z in (self.books, self.subtitles) if z is not None]
        return sum(known) / len(known) if known else None


def wordnet() -> tuple[dict[tuple[str, str], Unit], dict[str, tuple[str, str]]]:
    """Every WordNet unit, with each sense's usage labels, and each sense id's unit."""
    archive = verified("oewn", oewn.ARCHIVE, CACHE / "oewn-2025" / "download")
    meanings = oewn.load(archive)
    synsets, labels = {}, {}
    with zipfile.ZipFile(io.BytesIO(archive)) as zf:
        entries = {}
        for member in sorted(zf.namelist()):
            if member == "frames.json":
                continue
            data = json.loads(zf.read(member).decode("utf-8"))
            (entries if member.startswith("entries-") else synsets).update(data)
    for by_pos in entries.values():
        for entry in by_pos.values():
            for sense in entry.get("sense", ()):
                named = [synsets[x]["members"][0] for x in synsets[sense["synset"]].get("exemplifies", ())]
                named += [synsets[x]["members"][0] for x in sense.get("exemplifies", ()) if x in synsets]
                labels[sense["id"]] = tuple(named)
    # Sense-level labels name other senses; resolve them once every sense is known.
    by_sense = {m.sense_id: m.lemma for m in meanings}
    for by_pos in entries.values():
        for entry in by_pos.values():
            for sense in entry.get("sense", ()):
                extra = [by_sense[x] for x in sense.get("exemplifies", ()) if x in by_sense]
                if extra:
                    labels[sense["id"]] = tuple(dict.fromkeys(labels[sense["id"]] + tuple(extra)))

    units: dict[tuple[str, str], Unit] = {}
    owner: dict[str, tuple[str, str]] = {}
    for m in meanings:
        key = (m.lemma, m.pos)
        unit = units.setdefault(key, Unit(m.lemma, m.pos))
        unit.senses.append(Sense(m.definition, m.examples, labels.get(m.sense_id, ()), m.synset))
        unit.forms.update(m.forms)
        owner[m.sense_id] = key
    return units, owner


def word_lists(units: dict[tuple[str, str], Unit]) -> dict[str, int]:
    """Adds each list's membership and rank; returns how many headwords no WordNet unit matched."""
    by_word: dict[str, list[Unit]] = collections.defaultdict(list)
    for unit in units.values():
        by_word[unit.lemma.lower()].append(unit)

    def add(word: str, source: str, rank: int, pos: str | None = None, cefr: str | None = None):
        matches = [u for u in by_word.get(word, []) if pos is None or u.pos == pos]
        # A list's "testament" is the common word, not WordNet's capitalised "Testament".
        matches = [u for u in matches if u.lemma == word] or matches
        if not matches:
            key = (word, pos or "unknown")
            unit = units.setdefault(key, Unit(word, pos or "unknown"))
            by_word[word].append(unit)
            matches = [unit]
            missing[source] += 1
        for unit in matches:
            unit.sources.setdefault(source, rank)
            if cefr and (unit.cefr is None or cefr < unit.cefr):
                unit.cefr = cefr

    missing: collections.Counter = collections.Counter()
    for source, (registered, name, column) in LISTS.items():
        text = decoded(verified(registered, name))
        for rank, row in enumerate(csv.DictReader(io.StringIO(text)), start=1):
            word = (row.get(column) or "").strip().lower()
            if word:
                add(word, source, rank)
    for registered, name, source in (
        ("octanove-c1c2-1.0", "octanove-vocabulary-profile-c1c2-1.0.csv", "octanove"),
        ("cefrj-1.5", "cefrj-vocabulary-profile-1.5.csv", "cefrj"),
    ):
        text = decoded(verified(registered, name))
        for row in csv.DictReader(io.StringIO(text)):
            words = [w.strip() for w in (row.get("headword") or "").lower().split("/") if w.strip()]
            pos = {"noun": "noun", "verb": "verb", "adjective": "adjective", "adverb": "adverb"}.get(row.get("pos", ""))
            for word in words:
                add(word, source, 0, pos, (row.get("CEFR") or "").strip() or None)
    return dict(missing)


def inflections(unit: Unit) -> set[str]:
    """The lemma and its likely forms; a form that never occurs simply adds nothing to the counts."""
    w = unit.lemma
    forms = {w} | {f.lower() for f in unit.forms}
    if unit.pos in ("noun", "verb"):
        forms |= {w + "s", w + "es"}
        if len(w) > 1 and w.endswith("y") and w[-2] not in "aeiou":
            forms.add(w[:-1] + "ies")
    if unit.pos == "verb":
        forms |= {w + "ed", w + "d", w + "ing"}
        if w.endswith("e"):
            forms.add(w[:-1] + "ing")
        if w.endswith("y") and len(w) > 1 and w[-2] not in "aeiou":
            forms.add(w[:-1] + "ied")
        if len(w) > 2 and w[-1] not in "aeiouwxy" and w[-2] in "aeiou" and w[-3] not in "aeiou":
            forms |= {w + w[-1] + "ed", w + w[-1] + "ing"}
    return forms


def books_counts(folder: pathlib.Path, wanted: set[str]) -> tuple[dict[str, int], float]:
    """Summed matches per wanted token (tagged or not), and the corpus size for the same years."""
    totals = (folder / "download" / "totalcounts-1").read_text(encoding="utf-8").split("\t")
    size = sum(int(item.split(",")[1]) for item in totals if item.strip() and int(item.split(",")[0]) in YEARS_OF_BOOKS)
    counts: dict[str, int] = collections.defaultdict(int)
    shards = sorted((folder / "counts").glob("*.tsv"))
    if len(shards) != 24:
        raise SystemExit(f"expected 24 summed shards in {folder / 'counts'}, found {len(shards)}")
    for shard in shards:
        with shard.open(encoding="utf-8") as lines:
            for line in lines:
                token, count = line.rstrip("\n").split("\t")
                if token.partition("_")[0] in wanted:
                    counts[token] += int(count)
    return counts, size


def subtitle_counts() -> tuple[dict[str, int], int]:
    counts = {}
    for line in verified("frequencywords-2018", "en_full.txt").decode("utf-8").splitlines():
        word, _, count = line.rpartition(" ")
        counts[word] = int(count)
    return counts, sum(counts.values())


def measure(units: dict[tuple[str, str], Unit], books_folder: pathlib.Path) -> None:
    """Zipf frequency (log10 occurrences per billion words) of each single word's forms."""
    single = [u for u in units.values() if not u.multiword]
    wanted = set()
    for unit in single:
        wanted |= inflections(unit)
    books, size = books_counts(books_folder, wanted)
    subtitles, subtitle_size = subtitle_counts()
    for unit in single:
        forms = inflections(unit)
        tag = TAGGED.get(unit.pos)
        total = sum(books.get(f"{f}_{tag}", 0) for f in forms) if tag else sum(books.get(f, 0) for f in forms)
        unit.books = math.log10(total / size * 1e9) if total else None
        # Subtitles carry no part of speech: this class gets the share of the word it has in books.
        tagged = sum(books.get(f"{f}_{t}", 0) for f in forms for t in TAGGED.values())
        share = total / tagged if tag and tagged else 1.0
        spoken = sum(subtitles.get(f, 0) for f in forms) * share
        unit.subtitles = math.log10(spoken / subtitle_size * 1e9) if spoken >= 1 else None


def clean(units: dict[tuple[str, str], Unit]) -> tuple[list[Unit], list[tuple[str, int]]]:
    """Applies the cleaning steps in order; returns the units kept and the count left after each step."""
    steps: list[tuple[str, int]] = [("raw units", len(units))]
    kept = list(units.values())

    def step(name, keep):
        nonlocal kept
        kept = [u for u in kept if keep(u)]
        steps.append((name, len(kept)))

    listed = lambda u: bool(u.sources)
    step("without proper names and acronyms", lambda u: u.lemma == u.lemma.lower() or listed(u))
    step("words only, no digits or symbols", lambda u: all(TOKEN.fullmatch(w) for w in u.lemma.lower().split(" ")))
    step("longer than one letter", lambda u: len(u.lemma) > 1)
    for unit in kept:
        unit.senses = [s for s in unit.senses if not EXCLUDED_USAGE & set(s.usage)]
    step("with a meaning free of slurs, obscenity and archaism", lambda u: u.senses or listed(u))
    step(
        "with usage evidence (frequency, a list or, for phrases, an example)",
        lambda u: listed(u) or (any(s.examples for s in u.senses) if u.multiword else u.zipf is not None),
    )
    merged = merge_spellings(kept)
    steps.append(("after merging British and American spellings", len(merged)))
    return merged, steps


def merge_spellings(units: list[Unit]) -> list[Unit]:
    """Two spellings of one word (WordNet labels them) become the more frequent one, listing the other."""
    by_key = {(u.lemma, u.pos): u for u in units}
    by_synset: dict[tuple[str, str], list[Unit]] = collections.defaultdict(list)
    for unit in units:
        for sense in unit.senses:
            by_synset[(sense.synset, unit.pos)].append(unit)
    spelled = {"British spelling", "American spelling", "Australian spelling", "Canadian spelling"}
    gone: set[tuple[str, str]] = set()
    for unit in units:
        key = (unit.lemma, unit.pos)
        if key in gone or not any(spelled & set(s.usage) for s in unit.senses):
            continue
        for sense in unit.senses:
            for other in by_synset[(sense.synset, unit.pos)]:
                if other is unit or (other.lemma, other.pos) in gone or not similar(unit.lemma, other.lemma):
                    continue
                keep, drop = (unit, other) if (unit.zipf or 0) >= (other.zipf or 0) else (other, unit)
                keep.variants |= {drop.lemma} | drop.variants
                for source, rank in drop.sources.items():
                    keep.sources.setdefault(source, rank)
                keep.cefr = keep.cefr or drop.cefr
                gone.add((drop.lemma, drop.pos))
    return [u for k, u in by_key.items() if k not in gone]


def similar(a: str, b: str) -> bool:
    """Spelling variants differ by a few letters; synonyms with a spelling label must not merge."""
    if abs(len(a) - len(b)) > 3 or a[0] != b[0]:
        return False
    previous = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        row = [i]
        for j, y in enumerate(b, 1):
            row.append(min(previous[j] + 1, row[j - 1] + 1, previous[j - 1] + (x != y)))
        previous = row
    return previous[-1] <= 2


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--books", type=pathlib.Path, default=CACHE / "google-books-20200217")
    args = parser.parse_args()

    units, _ = wordnet()
    unmatched = word_lists(units)
    curriculum, errors = content.read_entries(ROOT / "content/entries")
    if errors:
        raise SystemExit("\n".join(errors))
    for entry in curriculum:
        pos = "verb" if entry.pos == "phrasal verb" else entry.pos
        unit = units.setdefault((entry.lemma, pos), Unit(entry.lemma, pos))
        unit.sources.setdefault("curriculum", 0)
    raw_meanings = sum(len(u.senses) for u in units.values())
    measure(units, args.books)
    kept, steps = clean(units)

    args.out.mkdir(parents=True, exist_ok=True)
    with (args.out / "candidates.tsv").open("w", encoding="utf-8", newline="") as out:
        writer = csv.writer(out, delimiter="\t", lineterminator="\n")
        writer.writerow(["lemma", "pos", "senses", "examples", "zipf", "books", "subtitles", "cefr", "lists", "variants",
                         "phrasal"])
        for u in sorted(kept, key=lambda u: (lookup_key(u.lemma), u.pos)):
            writer.writerow([
                u.lemma, u.pos, len(u.senses), sum(bool(s.examples) for s in u.senses),
                "" if u.zipf is None else f"{u.zipf:.2f}",
                "" if u.books is None else f"{u.books:.2f}",
                "" if u.subtitles is None else f"{u.subtitles:.2f}",
                u.cefr or "", ",".join(f"{k}:{v}" for k, v in sorted(u.sources.items())), ",".join(sorted(u.variants)),
                int(u.phrasal),
            ])
    inventory = {
        "rawCandidates": steps[0][1],
        "rawMeanings": raw_meanings,
        "steps": steps,
        "keptMeanings": sum(len(u.senses) for u in kept),
        "multiword": sum(u.multiword for u in kept),
        "phrasalVerbs": sum(u.phrasal for u in kept),
        "listHeadwordsOutsideWordNet": unmatched,
        "bySource": dict(collections.Counter(s for u in kept for s in u.sources)),
        "byPos": dict(collections.Counter(u.pos for u in kept)),
    }
    (args.out / "inventory.json").write_text(json.dumps(inventory, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(inventory, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
