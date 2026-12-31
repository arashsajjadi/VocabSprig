#!/usr/bin/env python3
"""Copies the catalogue facts the sentence checker evaluation needs into cases/facts.json.

A lookup follows the app: the first meaning, by its sort key, of any word with that form.
Run after a debug build, or pass the path of a built content.db.
"""

import json
import sqlite3
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
DEFAULT_DB = HERE.parents[1] / "android/app/build/generated/assets/buildDebugContent/content/content.db"
SOURCE = "vocabsprig.original"
DIRECTORIES = (HERE / "cases", HERE / "cases/dev", HERE / "cases/v2", HERE / "cases/holdout")


def rows(name, directory=HERE / "cases"):
    for line in (directory / name).read_text().splitlines():
        if line.strip() and not line.startswith("#"):
            yield line.split(" ~ ")


def terms():
    """Every word a usage case names."""
    found = set()
    for directory in DIRECTORIES:
        if (directory / "usage.txt").is_file():
            found |= {row[0].lower() for row in rows("usage.txt", directory)}
    return sorted(found)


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
    missing = [term for term in found if term not in present]
    print(f"{len(present)} of {len(found)} terms are in the catalogue -> {out}")
    if missing:
        raise SystemExit(f"Case words missing from the catalogue: {missing}")


if __name__ == "__main__":
    main()
