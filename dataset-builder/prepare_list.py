#!/usr/bin/env python3
"""Prepare a large word list on a computer, before building a package from it.

    python3 dataset-builder/prepare_list.py LIST.csv --out ~/my-list

Matches every row against the curriculum and writes, in --out:
  report.csv          each row with its status (matched, duplicate, ambiguous, invalid, new)
  pack.json           a package description to complete
  collections.json    the list in its original order; ambiguous rows are left for you to choose
  entries/drafts.jsonl  one commented line per new word, to complete and uncomment
Then build the package with export_lexpack.py. Keep your own lists outside the repository.
"""

from __future__ import annotations

import argparse
import collections
import csv
import io
import json
import pathlib
import re
import sys
import uuid

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from vsbuild import content  # noqa: E402
from vsbuild.text import lookup_key, nfc  # noqa: E402

CURRICULUM = ROOT / "content/entries"
MAX_TERM = 80
_HEADERS = {
    "term": {"word", "words", "term", "phrase", "headword", "lemma", "vocabulary", "item", "expression"},
    "pos": {"pos", "part of speech", "type", "class"},
    "hint": {"hint", "sense", "meaning", "gloss", "definition", "translation", "note"},
}
_POS = {
    "n": "noun", "noun": "noun", "v": "verb", "verb": "verb", "adj": "adjective", "adjective": "adjective",
    "adv": "adverb", "adverb": "adverb", "prep": "preposition", "preposition": "preposition",
    "conj": "conjunction", "conjunction": "conjunction", "phr v": "phrasal verb", "phrasal verb": "phrasal verb",
    "idiom": "idiom", "phrase": "phrase", "expression": "expression",
}
_BRACKETED = re.compile(r"(.*?[^\s(])\s*\(([A-Za-z. ]{1,20})\)")
_SEPARATOR = re.compile(r"\t|\s+[-–—=]\s+")


def _pos(value: str) -> str:
    return _POS.get(value.strip().lower().rstrip(".").replace(". ", " "), "")


def rows(data: bytes, is_csv: bool) -> list[tuple[int, str, str, str]]:
    """(line, term, part of speech, meaning) for each row of the list."""
    text = data.decode("utf-8-sig")
    if is_csv:
        first = text.split("\n", 1)[0]
        delimiter = max(",;\t", key=first.count)
        reader = csv.reader(io.StringIO(text), delimiter=delimiter, strict=True)
        records = []
        start = 1
        for cells in reader:
            if any(c.strip() for c in cells):
                records.append((start, cells))
            start = reader.line_num + 1
    else:
        records = []
        for number, line in enumerate(text.splitlines(), 1):
            if line.strip() and not line.lstrip().startswith("#"):
                cells = _SEPARATOR.split(line, maxsplit=2)
                if len(cells) == 1 and line.count(",") == 1:
                    cells = line.split(",")
                records.append((number, cells))

    columns = {"term": 0, "pos": None, "hint": 1}
    if is_csv and records:
        names = [c.strip().lower() for c in records[0][1]]
        found = {kind: next((i for i, n in enumerate(names) if n in words), None) for kind, words in _HEADERS.items()}
        if found["term"] is not None:
            columns, records = found, records[1:]

    result = []
    for line, cells in records:
        def cell(kind: str) -> str:
            index = columns[kind]
            return " ".join(nfc(cells[index]).split()) if index is not None and index < len(cells) else ""

        term, pos, hint = cell("term"), _pos(cell("pos")), cell("hint")
        if columns["pos"] is None and _pos(hint):
            pos, hint = _pos(hint), " ".join(nfc(cells[2]).split()) if len(cells) > 2 else ""
        bracketed = _BRACKETED.fullmatch(term)
        if bracketed and _pos(bracketed.group(2)):
            term, pos = bracketed.group(1), pos or _pos(bracketed.group(2))
        result.append((line, term, pos, hint))
    return result


def _same_class(row: str, sense: str) -> bool:
    verbs = {"verb", "phrasal verb"}
    return not row or row == sense or (row in verbs and sense in verbs)


def reconcile(listed: list[tuple[int, str, str, str]], curriculum: list[content.Entry]) -> list[dict]:
    """Give every row exactly one status, and never pick one of several meanings on its own."""
    by_form: dict[str, list[content.Entry]] = collections.defaultdict(list)
    for entry in curriculum:
        for surface in entry.surfaces:
            by_form[surface].append(entry)
    seen: set[tuple[str, str, str]] = set()
    claimed: set[str] = set()
    result = []
    for line, term, pos, hint in listed:
        row = {"line": line, "term": term, "pos": pos, "hint": hint, "keys": []}
        key = (lookup_key(term), pos, lookup_key(hint))
        if not term or len(term) > MAX_TERM or not any(c.isalpha() for c in term) or "<" in term:
            row["status"] = "invalid"
        elif key in seen:
            row["status"] = "duplicate"
        else:
            seen.add(key)
            found = sorted({e.key for e in by_form.get(key[0], []) if _same_class(pos, e.pos)})
            row["keys"] = found
            if not found:
                row["status"] = "new"
            elif len(found) > 1:
                row["status"] = "ambiguous"
            else:
                row["status"] = "duplicate" if found[0] in claimed else "matched"
                claimed.add(found[0])
        result.append(row)
    return result


def _draft_key(term: str, pos: str) -> str:
    slug = re.sub(r"[^a-z0-9'-]+", "_", lookup_key(term)).strip("_") or "word"
    return f"{slug}.{(pos or 'word').replace(' ', '_')}.1"


def prepare(source: pathlib.Path, out: pathlib.Path, title: str) -> dict:
    curriculum, errors = content.read_entries(CURRICULUM)
    if errors:
        raise ValueError("\n".join(errors[:20]))
    listed = rows(source.read_bytes(), source.suffix.lower() == ".csv")
    if not listed:
        raise ValueError("the list is empty")
    result = reconcile(listed, curriculum)

    items, drafts = [], {}
    for row in result:
        if row["status"] == "matched":
            items.append(row["keys"][0])
        elif row["status"] == "new":
            key = _draft_key(row["term"], row["pos"])
            drafts.setdefault(key, row)
            items.append(key)

    (out / "entries").mkdir(parents=True, exist_ok=True)
    with (out / "report.csv").open("w", encoding="utf-8", newline="") as stream:
        writer = csv.writer(stream)
        writer.writerow(["line", "term", "part of speech", "meaning", "status", "curriculum keys"])
        for row in result:
            writer.writerow([row["line"], row["term"], row["pos"], row["hint"], row["status"], " ".join(row["keys"])])
    pack = {
        "package_id": str(uuid.uuid4()), "revision": "1.0.0", "title": title, "locale": "en-CA",
        "rights_record": "own-list",
        "sources": [{"id": "own-list", "title": title, "license": "Private use",
                     "classification": "user supplied locally"}],
        "licenses": {},
    }
    (out / "pack.json").write_text(json.dumps(pack, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    collection = [{"id": "list", "title": title, "items": list(dict.fromkeys(items))}]
    (out / "collections.json").write_text(json.dumps(collection, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    lines = [
        "// " + json.dumps(
            {"key": key, "w": row["term"], "pos": row["pos"], "def": row["hint"], "reg": "neutral",
             "ex": [], "prac": "", "check": [], "col": [], "topics": []},
            ensure_ascii=False,
        )
        for key, row in drafts.items()
    ]
    (out / "entries" / "drafts.jsonl").write_text("".join(line + "\n" for line in lines), encoding="utf-8")

    counts = collections.Counter(row["status"] for row in result)
    return {"rows": len(result), **{s: counts[s] for s in ("matched", "duplicate", "ambiguous", "invalid", "new")},
            "drafts": len(drafts), "out": str(out)}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("list", type=pathlib.Path)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--title")
    args = parser.parse_args()
    out = args.out.expanduser().resolve()
    if out.is_relative_to(ROOT.parent):
        print("error: write your list outside the repository", file=sys.stderr)
        return 1
    try:
        report = prepare(args.list, out, args.title or args.list.stem.replace("_", " "))
    except (OSError, ValueError, csv.Error) as problem:
        print(f"error: {problem}", file=sys.stderr)
        return 1
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
