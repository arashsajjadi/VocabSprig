#!/usr/bin/env python3
"""Write a validated .lexpack from authored entries, using the curriculum's quality gates and exercises.

    python3 dataset-builder/export_lexpack.py SOURCE --out pack.lexpack

SOURCE holds pack.json (identity, sources and licence files), entries/*.jsonl in the authored format of
content/entries, and optionally collections.json. Entries that fail a gate are left out and reported.
Curriculum words keep their registered IDs, so installing the pack links to them instead of copying them.
"""

from __future__ import annotations

import argparse
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from build import entry_hash  # noqa: E402
from vsbuild import content, exercises, lexpack  # noqa: E402
from vsbuild.registry import Registry  # noqa: E402
from vsbuild.spellings import Spellings  # noqa: E402
from vsbuild.text import lookup_key  # noqa: E402

PACK_FIELDS = {"package_id", "revision", "title", "locale", "rights_record", "sources", "licenses"}


class ExportError(Exception):
    pass


def _slug(value: str) -> str:
    return "_".join(value.split())


def _entry_record(entry: content.Entry, sense_id: str, lexeme_id: str, source: str, quality: str) -> dict:
    record = {
        "schema": 1, "sense_id": sense_id, "lexeme_id": lexeme_id, "revision": 1,
        "lemma": entry.lemma, "kind": entry.kind, "pos": entry.pos, "definition": entry.definition,
        "forms": entry.forms, "variants": entry.variants, "topics": entry.topics, "functions": entry.functions,
        "register": entry.register,
        "collocations": [c.replace("{", "").replace("}", "") for c in entry.collocations],
        "examples": [{"role": "study", "text": s.text} for s in entry.study]
        + [{"role": "practice", "text": s.text} for s in [entry.practice, *entry.review]]
        + [{"role": "evaluation", "text": s.text} for s in entry.checks],
        "provenance": [{"source": source, "field": field} for field in ("definition", "examples")],
        "quality": quality,
    }
    if entry.note:
        record["usage_note"] = entry.note
    return record


def _exercise_record(item: dict, sense_id: str, quality: str) -> dict:
    payload = dict(item["payload"])
    record = {
        "schema": 1,
        "id": f"{sense_id}.{item['id'].rsplit('.', 1)[1]}",
        "revision": 1,
        "sense_ids": [sense_id],
        "type": lexpack.TYPE_NAMES[item["type"]],
        "purpose": item["partition"],
        "family": item["family"],
        "prompt": payload.pop("prompt"),
    }
    payload.pop("targets", None)
    if "explanation" in payload:
        record["feedback"] = payload.pop("explanation")
    if "parts" in payload:
        ids = [f"p{index}" for index in range(1, len(payload["parts"]) + 1)]
        record["parts"] = [{"id": i, "text": t} for i, t in zip(ids, payload.pop("parts"))]
        record["accepted_orders"] = [[ids[i] for i in order] for order in payload.pop("orders")]
    payload.pop("speakSeconds", None)
    record.update(payload)
    record["quality"] = quality
    return record


def export(source: pathlib.Path, out: pathlib.Path, *, curriculum_distractors: bool = True,
           registry_path: pathlib.Path | None = None) -> dict:
    """Build the package and return a report; raises ExportError when nothing valid can be written."""
    meta = json.loads((source / "pack.json").read_text(encoding="utf-8"))
    unknown = set(meta) - PACK_FIELDS
    if unknown:
        raise ExportError(f"unknown pack.json fields: {sorted(unknown)}")

    topics = {t["id"] for t in json.loads((ROOT / "content/topics.json").read_text(encoding="utf-8"))}
    entries, errors = content.read_entries(source / "entries")
    for entry in entries:
        content.validate(entry, topics)
    errors += content.validate_set(entries)
    if errors:
        raise ExportError("\n".join(errors))
    rejected = [{"key": e.key, "where": e.origin, "problems": e.problems} for e in entries if e.problems]
    clean = [e for e in entries if not e.problems]

    pool = list(clean)
    if curriculum_distractors:
        pool += [e for e in content.read_entries(ROOT / "content/entries")[0] if not e.problems]
    distractors = exercises.Distractors(pool)
    spellings = Spellings.read(ROOT / "evidence" / "spelling.tsv")
    registry = Registry(registry_path or ROOT / "registry" / "ids.tsv")
    primary = meta["rights_record"]

    ids: dict[str, str] = {}
    entry_records, exercise_records = [], []
    for entry in clean:
        record = registry.get("sense", entry.key)
        registered = record is not None and record.hash == entry_hash(entry)
        sense_id = record.id if registered else entry.key
        lexeme = registry.get("lexeme", f"{lookup_key(entry.lemma)}|{entry.pos}") if registered else None
        lexeme_id = lexeme.id if lexeme else f"{_slug(lookup_key(entry.lemma))}.{_slug(entry.pos)}"
        generated = exercises.generate(entry, sense_id, distractors, spellings)
        types = {g["type"] for g in generated}
        if not {"E02", "E03", "E27"} <= types:
            rejected.append({"key": entry.key, "where": entry.origin,
                             "problems": ["not enough unambiguous alternatives for a receptive item"]})
            continue
        ids[entry.key] = sense_id
        entry_records.append(_entry_record(entry, sense_id, lexeme_id, primary, "checked"))
        # The level screening belongs to the app's catalogue; a pack carries lesson exercises only.
        exercise_records += [_exercise_record(g, sense_id, "checked") for g in generated if g["type"] != "E29"]
    if not entry_records:
        raise ExportError("no entry passed the quality gates")

    collections, dropped = [], []
    collections_file = source / "collections.json"
    if collections_file.exists():
        for collection in json.loads(collections_file.read_text(encoding="utf-8")):
            items = []
            for position, key in enumerate(collection["items"], 1):
                known = ids.get(key)
                if known is None and registry.get("sense", key) is not None:
                    known = registry.get("sense", key).id
                if known is None:
                    dropped.append(f"{collection['id']}: {key}")
                    continue
                items.append({"sense_id": known, "line": position})
            collections.append({
                "id": collection["id"], "title": collection["title"],
                "description": collection.get("description", collection["title"]), "items": items,
            })

    licenses = {name: (source / path).resolve().read_bytes() for name, path in meta.get("licenses", {}).items()}
    lexpack.write_pack(out, package=meta, entries=entry_records, exercises=exercise_records,
                       collections=collections, sources=meta["sources"], licenses=licenses)
    problems = lexpack.check(out)
    if problems:
        out.unlink()
        raise ExportError("\n".join(problems[:50]))
    return {
        "package": str(out), "entries": len(entry_records), "exercises": len(exercise_records),
        "collections": len(collections), "rejected": rejected, "missingFromCollections": dropped,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("source", type=pathlib.Path)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--no-curriculum-distractors", action="store_true",
                        help="draw wrong options only from the pack's own entries")
    parser.add_argument("--report", type=pathlib.Path, help="write the JSON report here")
    args = parser.parse_args()
    try:
        report = export(args.source, args.out, curriculum_distractors=not args.no_curriculum_distractors)
    except (ExportError, OSError, KeyError, ValueError) as problem:
        print(f"error: {problem}", file=sys.stderr)
        return 1
    text = json.dumps(report, ensure_ascii=False, indent=2)
    if args.report:
        args.report.write_text(text + "\n", encoding="utf-8")
    print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
