#!/usr/bin/env python3
"""Turn generated records into content entries, keeping only those that pass every gate.

    python3 -I dataset-builder/expand/accept.py check --selection S.jsonl --generated G.jsonl... --out DIR
    python3 -I dataset-builder/expand/accept.py write --out DIR --verdicts V.jsonl... --registers R.jsonl

"check" applies the rules below and the app's own content gates, writing checked.jsonl and rejected.jsonl.
"write" keeps the checked entries a second model accepted and writes content/entries/90-extended-NN.jsonl.
An entry needs two study sentences, one practice and two check sentences. A sentence that fails a rule, or
that the second model rejects, is replaced by a spare review sentence that passed; without enough good ones
the word is left out. Related words are kept only if WordNet lists them for the chosen meaning, and a "formal"
or "informal" label only if the second model gives the same one (registers.py).
"""

from __future__ import annotations

import argparse
import collections
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from candidates import CACHE, verified  # noqa: E402
from expand import forms as inflect  # noqa: E402
from vsbuild import content, oewn  # noqa: E402
from vsbuild.text import lookup_key, tokens  # noqa: E402

PER_FILE = 500
# Dictionary shorthand a writer may copy, which a learner should read in full and a voice could not say.
SHORTHAND = re.compile(r"\b(sb|sth)\b")
# Rough words that have no place in lesson sentences.
BLOCKED = re.compile(
    r"\b(fuck\w*|shit\w*|bitch\w*|cunt|nigg\w*|fag+ot\w*|retard\w*|whore\w*|slut\w*|rape\w*|porn\w*)\b", re.I
)


def load(path: pathlib.Path) -> list[dict]:
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line.strip()]


def word_pattern(surfaces: list[str]) -> re.Pattern:
    ordered = sorted(set(surfaces), key=len, reverse=True)
    return re.compile(r"(?<![\w'’-])(" + "|".join(re.escape(s) for s in ordered) + r")(?![\w-])", re.I)


def build_forms(row: dict, written: dict) -> list[str]:
    lemma = row["lemma"]
    used = {w.strip().lower() for w in written["forms"]}
    for sentence in [*written["study"], written["practice"], *written["checks"], *written["review"]]:
        words = tokens(sentence.lower())
        used.update(words)
        used.update(" ".join(words[i:i + 2]) for i in range(len(words) - 1))
    listed = {f.lower() for f in row["forms"]}
    if row["pos"] in ("verb", "phrasal verb"):
        found = inflect.verb(lemma, used)
    elif row["pos"] == "noun":
        found = inflect.plural(lemma, used, listed)
    elif row["pos"] == "adjective":
        found = inflect.comparison(lemma, used)
    else:
        found = []
    return [f for f in found if f != lemma]


def mark(sentence: str, pattern: re.Pattern) -> str:
    """The sentence with braces around the single use of the word, or ValueError."""
    sentence = " ".join(sentence.split())
    found = list(pattern.finditer(sentence))
    if len(found) != 1:
        raise ValueError(f"uses the word {len(found)} times")
    m = found[0]
    return sentence[: m.start()] + "{" + m.group(1) + "}" + sentence[m.end():]


def arrange(study: list, practice, checks: list, review: list, usable) -> tuple | None:
    """The sentences for each role, keeping each where it was written if it is usable and filling a failed
    study, practice or check place from the usable review sentences. None when there are not enough."""
    spare = [s for s in review if usable(s)]
    placed = []
    for sentence in [*study, practice, *checks]:
        if usable(sentence):
            placed.append(sentence)
        elif spare:
            placed.append(spare.pop(0))
        else:
            return None
    return placed[:2], placed[2], placed[3:], spare


def synonym_sets() -> dict[tuple[str, str], set[str]]:
    """The words of each WordNet meaning, found by part of speech and definition."""
    meanings = oewn.load(verified("oewn", oewn.ARCHIVE, CACHE / "oewn-2025" / "download"))
    members: dict[str, set[str]] = collections.defaultdict(set)
    for meaning in meanings:
        members[meaning.synset].add(meaning.lemma.lower())
    return {(m.pos, m.definition): members[m.synset] for m in meanings}


def entry_of(row: dict, written: dict, synonymous: set[str] = frozenset()) -> dict:
    """The content entry a generated record describes; ValueError says why it cannot be one."""
    lemma, pos = row["lemma"], row["pos"]
    if not written["useful"]:
        raise ValueError("judged not worth teaching")
    if not 1 <= written["sense"] <= len(row["senses"]):
        raise ValueError("chose a meaning that does not exist")
    word_forms = build_forms(row, written)
    surfaces = [lemma, *word_forms, *row["variants"]]
    pattern = word_pattern(surfaces)
    definition = " ".join(written["definition"].split()).rstrip(".")
    if len(definition) > 140 or pattern.search(definition):
        raise ValueError("definition too long or uses the word")
    seen: set[str] = set()
    marked: dict[str, str] = {}
    for sentence in [*written["study"], written["practice"], *written["checks"], *written["review"]]:
        if not 7 <= len(sentence.split()) <= 24 or any(c in sentence for c in "\"“”{}") or BLOCKED.search(sentence):
            continue
        if lookup_key(sentence) in seen:
            continue
        try:
            marked[sentence] = mark(sentence, pattern)
        except ValueError:
            continue
        seen.add(lookup_key(sentence))
    arranged = arrange(written["study"], written["practice"], written["checks"], written["review"], marked.__contains__)
    if arranged is None:
        raise ValueError("too few usable sentences")
    study, practice, checks, review = arranged
    collocations = []
    for phrase in written["collocations"]:
        phrase = SHORTHAND.sub(lambda m: {"sb": "someone", "sth": "something"}[m[0]], " ".join(phrase.split()))
        phrase = phrase.strip(".").lower()
        if pattern.search(phrase) and 2 <= len(phrase.split()) <= 6 and not BLOCKED.search(phrase):
            collocations.append(mark(phrase, pattern) if len(pattern.findall(phrase)) == 1 else phrase)
    if not collocations:
        raise ValueError("no usable collocation")
    # Typing one of these is answered with "a similar meaning", so only WordNet's own synonyms stay.
    synonyms = [s.strip().lower() for s in written["synonyms"] if s.strip() and not pattern.search(s)]
    synonyms = [s for s in synonyms if s in synonymous]
    key = f"{lookup_key(lemma).replace(' ', '_')}.{pos.replace(' ', '_')}.1"
    entry = {"key": key, "w": lemma, "pos": pos, "def": definition}
    if written["register"] != "neutral":
        entry["reg"] = written["register"]
    entry |= {
        "ex": [marked[s] for s in study],
        "prac": marked[practice],
        "check": [marked[s] for s in checks],
        "rev": [marked[s] for s in review],
        "col": list(dict.fromkeys(collocations)),
    }
    if word_forms:
        entry["forms"] = word_forms
    if row["variants"]:
        entry["var"] = row["variants"]
    if synonyms:
        entry["syn"] = list(dict.fromkeys(synonyms))[:3]
    entry["topics"] = list(dict.fromkeys(written["topics"]))
    entry["tags"] = sorted(set(written["tags"]))
    return entry


def with_confirmed_register(entry: dict, label: str | None) -> dict:
    """The entry without a register label that the second model did not also give."""
    if entry.get("reg") and entry["reg"] != label:
        return {k: v for k, v in entry.items() if k != "reg"}
    return entry


def check(args) -> int:
    rows = {r["id"]: r for r in load(args.selection)}
    synonymous = synonym_sets()
    generated: dict[str, dict] = {}
    for path in args.generated:  # A later attempt replaces an earlier one.
        for item in load(path):
            generated[item["id"]] = item
    curriculum, errors = content.read_entries(ROOT / "content/entries")
    if errors:
        raise SystemExit("\n".join(errors))
    # Earlier output of "write" is replaced, so it does not count as taken.
    curriculum = [e for e in curriculum if not e.origin.startswith("90-extended-")]
    topic_ids = {t["id"] for t in json.loads((ROOT / "content/topics.json").read_text(encoding="utf-8"))}
    keys = {e.key for e in curriculum}
    sentences = {lookup_key(s.text) for e in curriculum for s in [*e.study, e.practice, *e.checks, *e.review]}
    checked, rejected = [], []
    for identifier, row in rows.items():
        if identifier not in generated:
            continue
        item = generated[identifier]
        try:
            chosen = item["written"].get("sense", 0)
            sense = row["senses"][chosen - 1] if 1 <= chosen <= len(row["senses"]) else None
            pos = "verb" if row["pos"] == "phrasal verb" else row["pos"]
            entry = entry_of(row, item["written"], synonymous.get((pos, sense["definition"]), set()) if sense else set())
            parsed = content.parse_entry(entry, "70-generated")
            content.validate(parsed, topic_ids)
            if parsed.problems:
                raise ValueError("; ".join(parsed.problems[:3]))
            if entry["key"] in keys:
                raise ValueError("key already used")
            used = [*parsed.study, parsed.practice, *parsed.checks, *parsed.review]
            own = {lookup_key(s.text) for s in used}
            if len(own) != len(used) or own & sentences:
                raise ValueError("sentence already used")
        except (ValueError, KeyError, TypeError) as problem:
            rejected.append({"id": identifier, "reason": str(problem)})
            continue
        keys.add(entry["key"])
        sentences |= own
        checked.append({"id": identifier, "entry": entry, "gloss": sense["definition"], "tier": row["tier"],
                        "lists": row["lists"], "model": item["model"]})
    args.out.mkdir(parents=True, exist_ok=True)
    for name, data in (("checked.jsonl", checked), ("rejected.jsonl", rejected)):
        (args.out / name).write_text("".join(json.dumps(d, ensure_ascii=False) + "\n" for d in data), encoding="utf-8")
    reasons = collections.Counter(re.sub(r"[:;].*|\d+", "", r["reason"]).strip() for r in rejected)
    print(json.dumps({"generated": len(generated), "checked": len(checked), "rejected": len(rejected),
                      "reasons": dict(reasons.most_common(12))}, indent=2))
    return 0


def accepted(entry: dict, verdict: dict) -> dict | None:
    """The entry with the sentences the second model accepted, or None when the word is left out."""
    sentences = [*entry["ex"], entry["prac"], *entry["check"], *entry["rev"]]
    judged = verdict["sentences_ok"]
    if not (verdict["definition_ok"] and verdict["collocations_ok"]) or len(judged) != len(sentences):
        return None
    good = {s for s, ok in zip(sentences, judged) if ok}
    arranged = arrange(entry["ex"], entry["prac"], entry["check"], entry["rev"], good.__contains__)
    if arranged is None:
        return None
    study, practice, checks, review = arranged
    return entry | {"ex": study, "prac": practice, "check": checks, "rev": review}


def write(args) -> int:
    checked = load(args.out / "checked.jsonl")
    verdicts: dict[str, dict] = {}
    for path in args.verdicts:
        for item in load(path):
            verdicts[item["id"]] = item
    labels = {item["id"]: item["label"] for path in args.registers for item in load(path)}
    kept = [
        c | {"entry": with_confirmed_register(entry, labels.get(c["id"]))}
        for c in checked if c["id"] in verdicts
        for entry in [accepted(c["entry"], verdicts[c["id"]]["verdict"])] if entry is not None
    ]
    kept.sort(key=lambda c: c["entry"]["key"])
    entries = ROOT / "content/entries"
    for old in entries.glob("90-extended-*.jsonl"):
        old.unlink()
    for number in range(0, len(kept), PER_FILE):
        chunk = kept[number:number + PER_FILE]
        header = (f"// Written by {chunk[0]['model']} from Open English WordNet 2025 meanings and accepted by "
                  f"{verdicts[chunk[0]['id']]['model']}. Machine-checked; not reviewed by a person.\n")
        lines = "".join(json.dumps(c["entry"], ensure_ascii=False, separators=(",", ":")) + "\n" for c in chunk)
        (entries / f"90-extended-{number // PER_FILE + 1:02d}.jsonl").write_text(header + lines, encoding="utf-8")
    summary = {
        "checked": len(checked),
        "judged": sum(c["id"] in verdicts for c in checked),
        "accepted": len(kept),
        "withSynonyms": sum(bool(c["entry"].get("syn")) for c in kept),
        "registers": dict(collections.Counter(c["entry"].get("reg", "unlabelled") for c in kept)),
        "byTier": dict(sorted(collections.Counter(c["tier"] for c in kept).items())),
        "lists": dict(collections.Counter(source for c in kept for source in c["lists"]).most_common()),
    }
    (args.out / "accepted.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(summary, indent=2))
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    one = commands.add_parser("check")
    one.add_argument("--selection", type=pathlib.Path, required=True)
    one.add_argument("--generated", type=pathlib.Path, nargs="+", required=True)
    one.add_argument("--out", type=pathlib.Path, required=True)
    two = commands.add_parser("write")
    two.add_argument("--out", type=pathlib.Path, required=True)
    two.add_argument("--verdicts", type=pathlib.Path, nargs="+", required=True)
    two.add_argument("--registers", type=pathlib.Path, nargs="+", default=[])
    args = parser.parse_args()
    return check(args) if args.command == "check" else write(args)


if __name__ == "__main__":
    sys.exit(main())
