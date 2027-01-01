"""Writing and self-checking .lexpack files. The app's parser is the authority on what it accepts; these
checks stop a producer from writing a package the app would refuse for an obvious reason."""

from __future__ import annotations

import hashlib
import json
import pathlib
import zipfile

from . import schema

FORMAT = "vocabsprig.lexpack"
# Fixed time and mode, so the same inputs give the same archive members.
_TIME = (1980, 1, 1, 0, 0, 0)
_MODE = 0o100644 << 16

TYPE_NAMES = {
    "E01": "word_recognition", "E02": "meaning_in_context", "E03": "definition_recall", "E04": "matching",
    "E05": "word_formation", "E06": "cloze", "E07": "sentence_builder", "E08": "error_correction",
    "E09": "paraphrase", "E10": "collocation", "E11": "dictation", "E12": "listen_and_choose",
    "E28": "word_choice",
    "E13": "listen_and_complete", "E14": "listen_and_summarise", "E15": "reading_comprehension",
    "E16": "infer_meaning", "E17": "read_aloud", "E18": "repeat_after_model", "E19": "shadowing",
    "E20": "minimal_pairs", "E21": "original_sentence", "E22": "spoken_sentence",
    "E23": "situational_response", "E24": "conversation", "E25": "paragraph", "E26": "presentation",
    "E27": "delayed_recall",
}


def jsonl(records) -> bytes:
    return "".join(json.dumps(r, ensure_ascii=False, separators=(",", ":")) + "\n" for r in records).encode("utf-8")


def document(value: object) -> bytes:
    return (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def manifest(members: dict[str, bytes], package: dict, entries: int, exercises: int) -> dict:
    listed = [
        {"path": name, "bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()}
        for name, data in sorted(members.items())
    ]
    return {
        "format": FORMAT, "schema": 1,
        "package_id": package["package_id"], "revision": package["revision"], "title": package["title"],
        "locale": package.get("locale", "en-CA"), "app_schema": {"min": 1, "max": 1},
        "counts": {"entries": entries, "exercises": exercises},
        "rights_record": package["rights_record"], "members": listed,
    }


def write_zip(path: pathlib.Path, members: dict[str, bytes]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    partial = path.with_name(path.name + ".part")
    with zipfile.ZipFile(partial, "w") as archive:
        for name, data in sorted(members.items()):
            info = zipfile.ZipInfo(name, date_time=_TIME)
            info.create_system = 3
            info.external_attr = _MODE
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, data, compresslevel=9)
    partial.replace(path)


def write_pack(path: pathlib.Path, *, package: dict, entries: list[dict], exercises: list[dict],
               collections: list[dict], sources: list[dict], licenses: dict[str, bytes]) -> dict:
    members = {
        "entries.jsonl": jsonl(entries),
        "exercises.jsonl": jsonl(exercises),
        "collections.json": document({"schema": 1, "collections": collections}),
        "sources.json": document({"schema": 1, "sources": sources}),
        **licenses,
    }
    described = manifest(members, package, len(entries), len(exercises))
    members["manifest.json"] = document(described)
    write_zip(path, members)
    return described


def _strict(pairs):
    result = {}
    for name, value in pairs:
        if name in result:
            raise ValueError(f"duplicate field {name!r}")
        result[name] = value
    return result


def loads(data: bytes):
    return json.loads(data.decode("utf-8"), object_pairs_hook=_strict)


def check(path: pathlib.Path) -> list[str]:
    """Schema, digest, count and reference problems of a written package."""
    problems: list[str] = []
    with zipfile.ZipFile(path) as archive:
        names = [i.filename for i in archive.infolist() if not i.is_dir()]
        if len(names) != len(set(names)):
            return ["a member appears twice"]
        data = {name: archive.read(name) for name in names}
    for required in ("manifest.json", "entries.jsonl", "exercises.jsonl", "collections.json", "sources.json"):
        if required not in data:
            return [f"missing {required}"]
    try:
        described = loads(data["manifest.json"])
        documents = {"sources": loads(data["sources.json"]), "collections": loads(data["collections.json"])}
        records = {
            kind: [loads(line) for line in data[f"{kind}.jsonl"].split(b"\n") if line.strip()]
            for kind in ("entries", "exercises")
        }
    except (ValueError, UnicodeDecodeError) as problem:
        return [f"unreadable: {problem}"]

    problems += schema.errors(described, schema.load("manifest"), "manifest.json")
    for name, value in documents.items():
        problems += schema.errors(value, schema.load(name), f"{name}.json")
    for kind, single in (("entries", "entry"), ("exercises", "exercise")):
        rules = schema.load(single)
        for number, record in enumerate(records[kind], 1):
            problems += schema.errors(record, rules, f"{kind}.jsonl:{number}")
    if problems:
        return problems

    listed = {m["path"]: m for m in described["members"]}
    if set(listed) != set(data) - {"manifest.json"}:
        problems.append("the manifest does not list exactly the other members")
    for name, member in listed.items():
        content = data.get(name, b"")
        if len(content) != member["bytes"] or hashlib.sha256(content).hexdigest() != member["sha256"]:
            problems.append(f"digest or size differs for {name}")
    if described["counts"] != {"entries": len(records["entries"]), "exercises": len(records["exercises"])}:
        problems.append("record counts differ from the manifest")
    senses = {r["sense_id"] for r in records["entries"]}
    if len(senses) != len(records["entries"]):
        problems.append("a sense id appears twice")
    for record in records["exercises"]:
        if not set(record["sense_ids"]) <= senses:
            problems.append(f"{record['id']} refers to an unknown sense")
    return problems
