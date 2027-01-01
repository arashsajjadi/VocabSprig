"""Load authored entries and apply the quality gates that decide eligibility."""

from __future__ import annotations

import json
import pathlib
import re
from dataclasses import dataclass, field

from .text import TARGET, contains_word, jaccard, lookup_key, marked, nfc, tokens

POS = {
    "noun", "verb", "adjective", "adverb", "preposition", "conjunction", "determiner", "pronoun",
    "interjection", "phrase", "phrasal verb", "idiom", "expression", "frame",
}
KINDS = {"word", "phrase", "collocation", "phrasal_verb", "idiom", "expression", "frame"}
REGISTERS = {"formal", "neutral", "informal", None}
TAGS = {"everyday", "work", "public", "academic", "advanced", "formal"}
ALLOWED_FIELDS = {
    "key", "w", "pos", "kind", "def", "note", "reg", "dia", "ex", "prac", "check", "col", "forms",
    "var", "syn", "topics", "fn", "tags", "chunks", "orders", "family", "wf", "err", "frame", "colx", "rev",
}
MAX_DEFINITION = 160
MAX_SENTENCE = 180


@dataclass
class Sentence:
    text: str
    start: int
    end: int

    @property
    def target(self) -> str:
        return self.text[self.start:self.end]


@dataclass
class Entry:
    key: str
    lemma: str
    pos: str
    kind: str
    definition: str
    note: str | None
    register: str | None
    dialect: str | None
    study: list[Sentence]
    practice: Sentence
    checks: list[Sentence]
    collocations: list[str]
    collocation_distractors: list[str]
    forms: list[str]
    variants: list[str]
    synonyms: list[str]
    topics: list[str]
    functions: list[str]
    tags: list[str]
    chunks: list[str] | None
    orders: list[list[int]] | None
    family: dict[str, str]
    word_formation: Sentence | None
    error_pair: tuple[str, str] | None
    frame: str | None
    origin: str
    problems: list[str] = field(default_factory=list)
    # Further gap sentences, so reviews are not always the same one.
    review: list[Sentence] = field(default_factory=list)

    @property
    def surfaces(self) -> set[str]:
        return {lookup_key(s) for s in [self.lemma, *self.forms, *self.variants]}


def read_entries(directory: pathlib.Path) -> tuple[list[Entry], list[str]]:
    """Read every *.jsonl file in name order. Returns entries and hard format errors."""
    entries: list[Entry] = []
    errors: list[str] = []
    for path in sorted(directory.glob("*.jsonl")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if not line.strip() or line.startswith("//"):
                continue
            where = f"{path.name}:{number}"
            try:
                entries.append(parse_entry(json.loads(line, object_pairs_hook=_no_duplicates), where))
            except (ValueError, KeyError, TypeError) as problem:
                errors.append(f"{where}: {problem}")
    return entries, errors


def add_review(entries: list[Entry], path: pathlib.Path) -> list[str]:
    """Attach the further gap sentences kept apart from the authored entries. Returns hard format errors."""
    by_key = {e.key: e for e in entries}
    errors: list[str] = []
    lines = path.read_text(encoding="utf-8").splitlines() if path.exists() else []
    for number, line in enumerate(lines, 1):
        if not line.strip() or line.startswith("//"):
            continue
        try:
            raw = json.loads(line, object_pairs_hook=_no_duplicates)
            entry = by_key.get(raw["key"])
            if entry is None or entry.review:
                raise ValueError(f"no authored entry takes {raw['key']!r}")
            entry.review = [Sentence(*marked(nfc(s))) for s in raw["rev"]]
        except (ValueError, KeyError, TypeError) as problem:
            errors.append(f"{path.name}:{number}: {problem}")
    return errors


def _no_duplicates(pairs: list[tuple[str, object]]) -> dict:
    result: dict = {}
    for name, value in pairs:
        if name in result:
            raise ValueError(f"duplicate field {name!r}")
        result[name] = value
    return result


def parse_entry(raw: dict, where: str) -> Entry:
    unknown = set(raw) - ALLOWED_FIELDS
    if unknown:
        raise ValueError(f"unknown fields {sorted(unknown)}")

    def sentence(value: str) -> Sentence:
        return Sentence(*marked(nfc(value)))

    pos = raw["pos"]
    kind = raw.get("kind") or ("phrasal_verb" if pos == "phrasal verb" else "idiom" if pos == "idiom" else "word")
    error_pair = raw.get("err")
    return Entry(
        key=raw["key"],
        lemma=nfc(raw["w"]),
        pos=pos,
        kind=kind,
        definition=nfc(raw["def"]),
        note=nfc(raw["note"]) if raw.get("note") else None,
        register=raw.get("reg"),
        dialect=raw.get("dia"),
        study=[sentence(s) for s in raw["ex"]],
        practice=sentence(raw["prac"]),
        checks=[sentence(s) for s in raw["check"]],
        review=[sentence(s) for s in raw.get("rev", [])],
        collocations=[nfc(c) for c in raw.get("col", [])],
        collocation_distractors=[nfc(c) for c in raw.get("colx", [])],
        forms=[nfc(f) for f in raw.get("forms", [])],
        variants=[nfc(v) for v in raw.get("var", [])],
        synonyms=[nfc(s) for s in raw.get("syn", [])],
        topics=list(raw["topics"]),
        functions=list(raw.get("fn", [])),
        tags=list(raw.get("tags", ["everyday"])),
        chunks=[nfc(c) for c in raw["chunks"]] if raw.get("chunks") else None,
        orders=raw.get("orders"),
        family={k: nfc(v) for k, v in raw.get("family", {}).items()},
        word_formation=sentence(raw["wf"]) if raw.get("wf") else None,
        error_pair=(nfc(error_pair[0]), nfc(error_pair[1])) if error_pair else None,
        frame=raw.get("frame"),
        origin=where,
    )


def validate(entry: Entry, topic_ids: set[str]) -> None:
    """Record every rule the entry breaks. An entry with problems is quarantined."""
    add = entry.problems.append
    if not re.fullmatch(r"[a-z0-9_'’-]+\.[a-z_]+\.\d+", entry.key):
        add("key must look like lemma.pos.1")
    if entry.pos not in POS:
        add(f"unknown part of speech {entry.pos!r}")
    if entry.kind not in KINDS:
        add(f"unknown kind {entry.kind!r}")
    if entry.register not in REGISTERS:
        add(f"unknown register {entry.register!r}")
    if not set(entry.tags) <= TAGS or not entry.tags:
        add("tags must be a non-empty subset of the tag list")
    if not entry.topics or not set(entry.topics) <= topic_ids:
        add("topics must name known topic ids")
    if not 8 <= len(entry.definition) <= MAX_DEFINITION:
        add("definition length out of range")
    for surface in entry.surfaces:
        if contains_word(entry.definition, surface):
            add(f"definition leaks the answer {surface!r}")
            break
    if len(entry.study) != 2:
        add("needs exactly two study sentences")
    if len(entry.checks) != 2:
        add("needs exactly two delayed-check sentences")
    if len(entry.review) > 3:
        add("at most three review sentences")
    sentences = [*entry.study, entry.practice, *entry.checks, *entry.review]
    for item in sentences:
        if not 15 <= len(item.text) <= MAX_SENTENCE:
            add(f"sentence length out of range: {item.text!r}")
        if not item.text.rstrip().endswith((".", "?", "!", '"', "'", "”")):
            add(f"sentence lacks end punctuation: {item.text!r}")
        if lookup_key(item.target) not in entry.surfaces:
            add(f"target {item.target!r} is not a listed form")
        outside = item.text[:item.start] + " " + item.text[item.end:]
        if contains_word(outside, entry.lemma):
            add(f"sentence repeats the answer outside the target: {item.text!r}")
    for i, left in enumerate(sentences):
        for right in sentences[i + 1:]:
            if jaccard(left.text, right.text) > 0.75:
                add(f"near-duplicate sentences: {left.text!r} / {right.text!r}")
    if not entry.collocations:
        add("needs at least one collocation")
    if entry.collocation_distractors:
        gap = collocation_gap(entry)
        wrong = {lookup_key(w) for w in entry.collocation_distractors}
        synonyms = {lookup_key(s) for s in entry.synonyms}
        if gap is None:
            add("collocation distractors need a {gap} or the word itself in the first collocation")
        elif len(wrong) != 3 or lookup_key(gap) in wrong or wrong & (synonyms | entry.surfaces):
            add("collocation distractors must be three distinct words that do not fit")
    if entry.chunks:
        if not 3 <= len(entry.chunks) <= 8:
            add("chunks must have 3 to 8 parts")
        orders = entry.orders or [list(range(len(entry.chunks)))]
        for order in orders:
            if sorted(order) != list(range(len(entry.chunks))):
                add("each accepted order must use every chunk once")
    if entry.error_pair and tokens(entry.error_pair[0]) == tokens(entry.error_pair[1]):
        add("error pair sentences are identical")
    if entry.word_formation and lookup_key(entry.word_formation.target) in entry.surfaces:
        add("word-formation target must be a different family form")
    if entry.word_formation and lookup_key(entry.word_formation.target) not in {
        lookup_key(v) for v in entry.family.values()
    }:
        add("word-formation target must be listed in family")


def collocation_gap(entry: Entry) -> str | None:
    """The word blanked in the first collocation: the {marked} part, else a form of the entry."""
    if not entry.collocations:
        return None
    phrase = entry.collocations[0]
    if "{" in phrase:
        match = TARGET.search(phrase)
        return match.group(1) if match else None
    return next((s for s in [entry.lemma, *entry.forms] if contains_word(phrase, s)), None)


def validate_set(entries: list[Entry]) -> list[str]:
    """Cross-entry rules: unique keys and senses. Returns hard errors."""
    errors: list[str] = []
    keys: dict[str, str] = {}
    senses: dict[tuple[str, str], list[Entry]] = {}
    sentences: dict[str, str] = {}
    for entry in entries:
        if entry.key in keys:
            errors.append(f"duplicate key {entry.key} at {entry.origin} and {keys[entry.key]}")
        keys[entry.key] = entry.origin
        for sentence in [*entry.study, entry.practice, *entry.checks, *entry.review]:
            seen = sentences.setdefault(lookup_key(sentence.text), entry.key)
            if seen != entry.key:
                entry.problems.append(f"sentence already used by {seen}: {sentence.text!r}")
        meanings = senses.setdefault((lookup_key(entry.lemma), entry.pos), [])
        same = next((other for other in meanings if jaccard(other.definition, entry.definition) > 0.6), None)
        if same is None:
            meanings.append(entry)
        else:
            entry.problems.append(f"same meaning as {same.key}")
    return errors
