#!/usr/bin/env python3
"""Copies the catalogue facts the tutor evaluation needs into cases/facts.json.

A lookup follows the app: the first meaning, by its sort key, of any word with that form.
Run after a debug build, or pass the path of a built content.db.
"""

import json
import re
import sqlite3
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
DEFAULT_DB = HERE.parents[1] / "android/app/build/generated/assets/buildDebugContent/content/content.db"
SOURCE = "vocabsprig.original"


def rows(name, directory=HERE / "cases"):
    for line in (directory / name).read_text().splitlines():
        if line.strip() and not line.startswith("#"):
            yield line.split(" ~ ")


def terms():
    """Every word a case or thread could make the app look up."""
    found, messages = set(), []
    for directory in (HERE / "cases", HERE / "cases/dev", HERE / "cases/v2", HERE / "cases/holdout"):
        if not directory.is_dir():
            continue
        found |= {row[0] for name in ("usage.txt", "practice.txt") for row in rows(name, directory)}
        messages += [row[0] for row in rows("contrasts.txt", directory)]
        for thread in json.loads((directory / "threads.json").read_text()):
            found.add(thread.get("word", ""))
            for turn in thread["turns"]:
                found.add(turn.get("word", ""))
                messages.append(turn.get("learner", ""))
    for message in messages:
        found.update(re.findall(r"[^\W\d_]+(?:['-][^\W\d_]+)*", message))
    return sorted({term.lower() for term in found if term})


def facts(db, term):
    row = db.execute(
        "SELECT s.id, l.lemma, l.pos, s.definition, s.usageNote, l.forms, s.sourceId "
        "FROM sense s JOIN lexeme l ON l.id = s.lexemeId "
        "WHERE s.lexemeId IN (SELECT lexemeId FROM word_form WHERE lookup = ?) ORDER BY s.sortKey LIMIT 1",
        (term,),
    ).fetchone()
    if row is None:
        return None
    sense, lemma, pos, meaning, note, forms, source = row
    if source != SOURCE:
        raise SystemExit(f"{term}: {source} content cannot be copied without its attribution")
    examples = db.execute(
        "SELECT text FROM example WHERE senseId = ? AND role = 'study' AND sourceId = ? ORDER BY role, id LIMIT 1",
        (sense, SOURCE),
    ).fetchall()
    collocations = db.execute("SELECT text FROM collocation WHERE senseId = ? ORDER BY id", (sense,)).fetchall()
    return {
        "senseId": sense,
        "lemma": lemma,
        "pos": pos,
        "meaning": meaning,
        "example": examples[0][0] if examples else None,
        "collocations": [c[0] for c in collocations],
        "usageNote": note,
        "forms": json.loads(forms),
    }


def main():
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT_DB
    db = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    found = {term: facts(db, term) for term in terms()}
    present = {term: value for term, value in found.items() if value}
    out = HERE / "cases/facts.json"
    out.write_text(json.dumps(present, indent=1, ensure_ascii=False, sort_keys=True) + "\n")
    missing = [
        row[0]
        for directory in (HERE / "cases", HERE / "cases/dev", HERE / "cases/v2", HERE / "cases/holdout")
        for name in ("usage.txt", "practice.txt")
        if (directory / name).is_file()
        for row in rows(name, directory)
        if row[0].lower() not in present
    ]
    print(f"{len(present)} of {len(found)} terms are in the catalogue -> {out}")
    if missing:
        raise SystemExit(f"Case targets missing from the catalogue: {sorted(set(missing))}")


if __name__ == "__main__":
    main()
