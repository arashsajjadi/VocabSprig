#!/usr/bin/env python3
"""Audit every exercise in a built content database for defects a learner would meet.

    python3 dataset-builder/audit_content.py path/to/content.db [--json report.json]

These are automated checks, not a human review. Each finding names the sense and exercise type; the
summary counts items checked and findings per check.
"""

from __future__ import annotations

import argparse
import collections
import json
import re
import sqlite3
import sys

BLANK = "_____"
WORDS = re.compile(r"[a-z0-9]+(?:['\u2019-][a-z0-9]+)*")


def words(text: str) -> list[str]:
    return WORDS.findall(text.lower())


def contains(text: str, phrase: str) -> bool:
    haystack, needle = words(text), words(phrase)
    return bool(needle) and any(haystack[i : i + len(needle)] == needle for i in range(len(haystack) - len(needle) + 1))


def fold(text: str) -> str:
    return " ".join(words(text))


def load(path: str):
    db = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    db.row_factory = sqlite3.Row
    lexeme = {r["id"]: dict(r) for r in db.execute("select * from lexeme")}
    senses = {r["id"]: dict(r) for r in db.execute("select * from sense")}
    forms = collections.defaultdict(set)
    for r in db.execute("select * from word_form"):
        forms[r["lexemeId"]].add(r["form"] if "form" in r.keys() else r["text"])
    for sense in senses.values():
        entry = lexeme[sense["lexemeId"]]
        sense["lemma"] = entry["lemma"]
        sense["pos"] = entry["pos"]
        sense["forms"] = {entry["lemma"]} | forms[sense["lexemeId"]]
    exercises = [dict(r) for r in db.execute("select * from exercise")]
    return senses, exercises


def audit(senses, exercises):
    findings = []
    checked = collections.Counter()

    def report(check, sense_id, exercise_type, detail):
        lemma = senses[sense_id]["lemma"] if sense_id in senses else ""
        findings.append({"check": check, "sense": sense_id, "word": lemma, "type": exercise_type, "detail": detail})

    real_words = {w.lower() for s in senses.values() for form in s["forms"] for w in words(form)}
    by_definition = collections.defaultdict(list)
    for sense_id, sense in senses.items():
        definition = (sense["definition"] or "").strip()
        checked["definition"] += 1
        if not definition:
            report("definition missing", sense_id, "-", "")
            continue
        if any(contains(definition, form) for form in sense["forms"]):
            report("definition uses the word", sense_id, "-", definition)
        if len(definition) > 160:
            report("definition over 160 characters", sense_id, "-", definition)
        by_definition[(fold(definition), sense["pos"])].append(sense_id)
    # Words sharing a definition must each accept the other when typed recall asks with that definition.
    taken = collections.defaultdict(set)
    for exercise in exercises:
        if exercise["type"] == "E03":
            payload = json.loads(exercise["payload"])
            taken[exercise["senseId"]] |= {fold(a) for a in payload.get("accepted", []) + payload.get("synonyms", [])}
    for ids in by_definition.values():
        missing = [(a, b) for a in ids for b in ids if a != b and fold(senses[b]["lemma"]) not in taken[a]]
        if missing:
            report("another word with the same definition is not accepted", missing[0][0], "-",
                   ", ".join(f"{senses[a]['lemma']} rejects {senses[b]['lemma']}" for a, b in missing))

    sentences = collections.defaultdict(set)
    for exercise in exercises:
        kind, sense_id = exercise["type"], exercise["senseId"]
        payload = json.loads(exercise["payload"])
        checked[kind] += 1
        sense = senses.get(sense_id)
        options = payload.get("options")
        correct = payload.get("correct")
        accepted = payload.get("accepted", [])
        text = payload.get("text", "")
        if options is not None:
            folded = [fold(o) for o in options]
            if len(set(folded)) != len(folded):
                report("repeated option", sense_id, kind, " | ".join(options))
            if correct is None or not 0 <= correct < len(options):
                report("no correct option", sense_id, kind, " | ".join(options))
        if sense is None:
            continue
        if BLANK in text:
            shown = text.replace(BLANK, " ")
            for answer in accepted:
                if contains(shown, answer):
                    report("answer visible beside the blank", sense_id, kind, f"{answer}: {text}")
        if kind in ("E03",) and any(contains(text, a) for a in accepted):
            report("answer visible in the question", sense_id, kind, text)
        if kind in ("E02", "E12") and options and correct is not None:
            if fold(options[correct]) != fold(sense["definition"]):
                report("marked meaning is not the word's definition", sense_id, kind, options[correct])
        if kind == "E06" and options:
            synonyms = {fold(s) for s in payload.get("synonyms", [])}
            for index, option in enumerate(options):
                if index != correct and fold(option) in synonyms:
                    report("a synonym is offered as a wrong word", sense_id, kind, f"{option}: {text}")
        if kind in ("E28", "E29") and options and correct is not None:
            if len(options) != 4:
                report("not four words", sense_id, kind, " | ".join(options))
        if kind == "E29" and (any(" " in o for o in options or []) or exercise["partition"] != "assessment"):
            report("screening item is not single words held apart from lessons", sense_id, kind, text)
        if kind == "E01" and options:
            for index, option in enumerate(options):
                if index != correct and option.lower() in real_words:
                    report("an invented word is a real word", sense_id, kind, option)
        if kind == "E07":
            parts, orders = payload.get("parts", []), payload.get("orders", [])
            if not orders or any(sorted(order) != list(range(len(parts))) for order in orders):
                report("sentence parts cannot be arranged", sense_id, kind, str(parts))
        if kind == "E08" and not payload.get("unchanged") and accepted and fold(text) == fold(accepted[0]):
            report("correction changes nothing", sense_id, kind, text)
        if text and kind in ("E06", "E27", "E13") and accepted:
            sentences[fold(text.replace(BLANK, accepted[0]))].add(sense_id)
    for sentence, ids in sentences.items():
        if len(ids) > 1:
            report("one sentence tests several words", sorted(ids)[0], "-", sentence)
    return checked, findings


def main(arguments: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("database")
    parser.add_argument("--json")
    options = parser.parse_args(arguments)
    senses, exercises = load(options.database)
    checked, findings = audit(senses, exercises)
    counts = collections.Counter(f["check"] for f in findings)
    print(f"{len(senses)} senses, {len(exercises)} exercises, {len({e['type'] for e in exercises})} types")
    for check, count in counts.most_common():
        print(f"{count:6} {check}")
    if options.json:
        with open(options.json, "w", encoding="utf-8") as out:
            json.dump({"checked": checked, "findings": findings}, out, indent=1)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
