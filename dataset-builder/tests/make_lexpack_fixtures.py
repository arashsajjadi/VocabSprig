#!/usr/bin/env python3
"""Regenerate the committed package fixtures used by the app's and the builder's tests.

    python3 dataset-builder/tests/make_lexpack_fixtures.py

Invalid packages are otherwise-valid ones with exactly one fault; expected.json names the rejection each
must get, with any tightened limits. Stored members and fixed times keep the files reproducible.
"""

from __future__ import annotations

import copy
import hashlib
import io
import json
import pathlib
import sys
import warnings
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from export_lexpack import export  # noqa: E402
import export_oewn_pack  # noqa: E402
from vsbuild import lexpack, oewn  # noqa: E402

OUT = ROOT / "tests/fixtures/lexpack"
PACKAGE_ID = "c0a4c5e2-9d1f-4a37-8b21-6f0e2d9a7b15"
NOTICE = b"Original test fixture text for VocabSprig, Apache License 2.0.\n"


def entry(sense: str, lemma: str, pos: str, definition: str, study: str, practice: str, evaluation: str) -> dict:
    return {
        "schema": 1, "sense_id": sense, "lexeme_id": f"{lemma}.{pos}", "revision": 1, "lemma": lemma,
        "kind": "word", "pos": pos, "definition": definition, "topics": ["nature"],
        "examples": [
            {"role": "study", "text": study}, {"role": "practice", "text": practice},
            {"role": "evaluation", "text": evaluation},
        ],
        "provenance": [{"source": "fixture.original", "field": "definition"}], "quality": "checked",
    }


ENTRIES = [
    entry("fx.trellis", "trellis", "noun", "a frame of crossed strips that climbing plants grow up",
          "The beans climbed the trellis by the fence.", "Paint the trellis before spring.",
          "A trellis leaned against the old shed."),
    entry("fx.mulch", "mulch", "noun", "a layer of bark or straw that keeps soil moist",
          "A layer of mulch stops the weeds.", "Spread mulch around each plant.",
          "The mulch kept the bed damp all week."),
]

OPTIONS = ["a frame of crossed strips that climbing plants grow up", "a layer of bark or straw that keeps soil moist",
           "a tool for cutting long grass", "a container for carrying water"]

EXERCISES = [
    {"schema": 1, "id": "fx.trellis.E02", "revision": 1, "sense_ids": ["fx.trellis"], "type": "meaning_in_context",
     "purpose": "practice", "prompt": "What does trellis mean here?", "text": "The beans climbed the trellis by the fence.",
     "options": OPTIONS, "correct": 0, "quality": "checked"},
    {"schema": 1, "id": "fx.trellis.E03", "revision": 1, "sense_ids": ["fx.trellis"], "type": "definition_recall",
     "purpose": "practice", "prompt": "Type the word that means this.",
     "text": "A frame of crossed strips that climbing plants grow up", "accepted": ["trellis"], "quality": "checked"},
    {"schema": 1, "id": "fx.trellis.E06", "revision": 1, "sense_ids": ["fx.trellis"], "type": "cloze",
     "purpose": "practice", "prompt": "Type the missing word.", "text": "Paint the _____ before spring.",
     "accepted": ["trellis"], "quality": "checked"},
]

COLLECTIONS = [{"id": "fixture", "title": "Fixture words",
                "items": [{"sense_id": "fx.trellis", "line": 1}, {"sense_id": "fx.mulch", "line": 2}]}]

SOURCES = [{"id": "fixture.original", "title": "Original fixture text", "license": "Apache-2.0",
            "classification": "bundle", "license_file": "LICENSES/NOTICE.txt"}]


def lines(records) -> bytes:
    return "".join(json.dumps(r, ensure_ascii=False) + "\n" for r in records).encode("utf-8")


def document(value) -> bytes:
    return (json.dumps(value, ensure_ascii=False, indent=1) + "\n").encode("utf-8")


def base(entries=None, exercises=None, collections=None, sources=None) -> dict[str, bytes]:
    return {
        "entries.jsonl": lines(ENTRIES if entries is None else entries),
        "exercises.jsonl": lines(EXERCISES if exercises is None else exercises),
        "collections.json": document({"schema": 1, "collections": COLLECTIONS if collections is None else collections}),
        "sources.json": document({"schema": 1, "sources": SOURCES if sources is None else sources}),
        "LICENSES/NOTICE.txt": NOTICE,
    }


def manifest(members: dict[str, bytes], *, entries=2, exercises=3, revision="1", title="Fixture words",
             edit=None) -> bytes:
    described = {
        "format": "vocabsprig.lexpack", "schema": 1, "package_id": PACKAGE_ID, "revision": revision,
        "title": title, "locale": "en-CA", "app_schema": {"min": 1, "max": 1},
        "counts": {"entries": entries, "exercises": exercises}, "rights_record": "fixture.original",
        "members": [{"path": n, "bytes": len(d), "sha256": hashlib.sha256(d).hexdigest()}
                    for n, d in sorted(members.items())],
    }
    if edit:
        edit(described)
    return document(described)


def info(name: str, mode: int = 0o100644) -> zipfile.ZipInfo:
    item = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
    item.create_system = 3
    item.external_attr = mode << 16
    item.compress_type = zipfile.ZIP_STORED
    return item


def zipped(files: list[tuple[zipfile.ZipInfo, bytes]]) -> bytes:
    buffer = io.BytesIO()
    with warnings.catch_warnings(), zipfile.ZipFile(buffer, "w") as archive:
        warnings.simplefilter("ignore")  # duplicate names are the point of one fixture
        for item, data in files:
            archive.writestr(item, data)
    return buffer.getvalue()


def pack(members: dict[str, bytes], extra: list[tuple[zipfile.ZipInfo, bytes]] = (), *, listed_extra=True,
         **manifest_options) -> bytes:
    """A package of [members] plus [extra] entries, which the manifest lists too unless told otherwise."""
    everything = dict(members)
    if listed_extra:
        for item, data in extra:
            everything[item.filename] = data
    described = manifest(everything, **manifest_options)
    files = [(info("manifest.json"), described)]
    files += [(info(name), data) for name, data in sorted(members.items())]
    return zipped(files + list(extra))


def encrypted_flag(data: bytes) -> bytes:
    patched = bytearray(data)
    for signature, offset in ((b"PK\x03\x04", 6), (b"PK\x01\x02", 8)):
        patched[patched.index(signature) + offset] |= 1
    return bytes(patched)


def with_entry(change) -> list[dict]:
    entries = copy.deepcopy(ENTRIES)
    change(entries[0])
    return entries


def with_exercise(index: int, change) -> list[dict]:
    exercises = copy.deepcopy(EXERCISES)
    change(exercises[index])
    return exercises


def invalid() -> dict[str, tuple[bytes, str, dict]]:
    """name -> (package bytes, expected error code, policy overrides)."""
    good = pack(base())
    entry_lines = lines(ENTRIES).decode("utf-8").splitlines()

    def members_with(name: str, data: bytes) -> dict[str, bytes]:
        return {**base(), name: data}

    cases: dict[str, tuple] = {
        "not_a_package": (b"word,meaning\ntrellis,a frame for plants\n", "not_a_package"),
        "truncated": (good[: len(good) * 2 // 3], "corrupt_archive"),
        "encrypted": (encrypted_flag(good), "unsupported_archive"),
        "too_large_file": (good, "archive_too_large", {"maxArchiveBytes": 500}),
        "too_large_expanded": (good, "expanded_too_large", {"maxExpandedBytes": 1000}),
        "too_many_members": (good, "too_many_members", {"maxMembers": 4}),
        "record_too_large": (good, "record_too_large", {"maxRecordBytes": 200}),
        "absolute_path": (pack(base(), [(info("/etc/words.txt"), b"x")]), "absolute_path"),
        "path_traversal": (pack(base(), [(info("LICENSES/../../words.txt"), b"x")]), "path_traversal"),
        "symlink": (pack(base(), [(info("LICENSES/link.txt", 0o120777), b"/data/learner.db")]), "symlink"),
        "duplicate_member": (pack(base(), [(info("entries.jsonl"), lines(ENTRIES))], listed_extra=False),
                             "duplicate_member"),
        "confusable_case": (pack(base(), [(info("LICENSES/notice.txt"), NOTICE)]), "confusable_member"),
        "confusable_lookalike": (pack(base(), [(info("entr\u0456es.jsonl"), b"")]), "confusable_member"),
        "nested_archive": (pack(base(), [(info("media/more.zip"), good)]), "nested_archive"),
        "hidden_archive": (pack(members_with("LICENSES/extra.txt", good)), "nested_archive"),
        "script_file": (pack(base(), [(info("LICENSES/setup.sh"), b"echo hello\n")]), "script"),
        "script_content": (pack(members_with("LICENSES/readme.txt", b"#!/bin/sh\necho hello\n")), "script"),
        "unexpected_member": (pack(base(), [(info("notes.txt"), b"x")]), "unexpected_member"),
        "missing_member": (pack({k: v for k, v in base().items() if k != "sources.json"}), "missing_member"),
        "invalid_utf8": (pack(members_with("entries.jsonl", lines(ENTRIES).replace(b"moist", b"mo\xffst"))),
                         "invalid_utf8"),
        "invalid_json": (pack(members_with("entries.jsonl", lines(ENTRIES)[:-40])), "invalid_json"),
        "duplicate_key": (pack(members_with("entries.jsonl", (
            entry_lines[0].replace('"lemma": "trellis"', '"lemma": "trellis", "lemma": "weed"') + "\n"
            + entry_lines[1] + "\n").encode("utf-8"))), "duplicate_key"),
        "invalid_field": (pack(base(entries=with_entry(lambda e: e.update(sql="DELETE FROM events")))),
                          "invalid_field"),
        "unsafe_text": (pack(base(entries=with_entry(
            lambda e: e.update(definition="a frame <img src=x onerror=alert(1)>")))), "unsafe_text"),
        "unsupported_schema": (pack(base(), edit=lambda m: m.update(schema=2)), "unsupported_version"),
        "unsupported_app": (pack(base(), edit=lambda m: m.update(app_schema={"min": 2, "max": 3})),
                            "unsupported_version"),
        "unknown_feature": (pack(base(), edit=lambda m: m.update(required_features=["signed-media"])),
                            "unknown_feature"),
        "digest_mismatch": (pack(base(), edit=lambda m: m["members"][0].update(sha256="0" * 64)), "digest_mismatch"),
        "size_mismatch": (pack(base(), edit=lambda m: m["members"][1].update(bytes=m["members"][1]["bytes"] + 1)),
                          "size_mismatch"),
        "count_mismatch": (pack(base(), entries=3), "count_mismatch"),
        "duplicate_id": (pack(base(entries=ENTRIES + [ENTRIES[0]]), entries=3), "duplicate_id"),
        "broken_reference": (pack(base(exercises=with_exercise(0, lambda x: x.update(sense_ids=["fx.unknown"])))),
                             "broken_reference"),
        "rights_reference_only": (pack(base(sources=[{**SOURCES[0], "classification": "reference only"}])),
                                  "rights_refused"),
        "rights_no_licence": (pack(base(sources=[{k: v for k, v in SOURCES[0].items() if k != "license_file"}])),
                              "rights_refused"),
        "invalid_exercise": (pack(base(exercises=with_exercise(0, lambda x: x.update(correct=5)))),
                             "invalid_exercise"),
        "answer_shown": (pack(base(exercises=with_exercise(1, lambda x: x.update(text="A trellis for climbing plants")))),
                         "invalid_exercise"),
        "held_out_leak": (pack(base(exercises=with_exercise(
            0, lambda x: x.update(text="A trellis leaned against the old shed.")))), "held_out_leak"),
        "held_out_leak_gap": (pack(base(exercises=with_exercise(
            2, lambda x: x.update(text="A _____ leaned against the old shed.")))), "held_out_leak"),
        "catalogue_conflict": (pack(base(
            entries=with_entry(lambda e: e.update(sense_id="vs.s.000001")),
            exercises=[], collections=[]), exercises=0), "catalogue_conflict"),
    }
    return {name: (case[0], case[1], case[2] if len(case) > 2 else {}) for name, case in cases.items()}


def updates() -> dict[str, bytes]:
    """Later packages with the same identity, for install, update and conflict tests."""
    changed = with_entry(lambda e: e.update(definition="an open wooden frame that holds up climbing plants"))
    changed[0]["revision"] = 2
    linked = ENTRIES + [entry("vs.s.001341", "compost", "verb", "to let food scraps rot into soil",
                              "We compost our peels.", "They compost leaves each fall.", "Do you compost at home?")]
    linked_collections = [{"id": "fixture", "title": "Fixture words", "items": [
        {"sense_id": "fx.mulch", "line": 1}, {"sense_id": "vs.s.001341", "line": 2}]}]
    return {
        "base": pack(base()),
        "same_revision_other_content": pack(base(entries=changed)),
        "next_revision": pack(base(entries=changed[:1], exercises=EXERCISES[:2], collections=[
            {"id": "fixture", "title": "Fixture words", "items": [{"sense_id": "fx.trellis"}]}]),
            entries=1, exercises=2, revision="2"),
        "linked": pack(base(entries=linked, collections=linked_collections), entries=3),
        "sql_text": pack(base(entries=with_entry(
            lambda e: e.update(definition="a frame'); DROP TABLE overlay_sense; -- for plants"))), revision="3"),
    }


def handmade() -> tuple[dict[str, bytes], dict]:
    """Every fixture built here by hand (path -> bytes), and the expected rejections."""
    files = {"valid/minimal.lexpack": pack(base())}
    files.update({f"update/{name}.lexpack": data for name, data in updates().items()})
    expected = {}
    for name, (data, code, policy) in invalid().items():
        files[f"invalid/{name}.lexpack"] = data
        expected[f"invalid/{name}.lexpack"] = {"error": code, **({"policy": policy} if policy else {})}
    return files, expected


def reference_pack(path: pathlib.Path) -> None:
    """A lookup-only package shaped like the Open English WordNet export, sense keys and all."""
    meanings = [
        oewn.Meaning("carry_out%2:36:00::", "carry out", "verb", "01-v", "pursue to a conclusion",
                     ("She carries out the plan.",), ()),
        oewn.Meaning("o'clock%4:02:00::", "o'clock", "adverb", "02-r", "according to the clock",
                     ("It is five o'clock.",), ()),
    ]
    package = {"package_id": "f2b6d0a9-4c1e-4f7a-8a5d-3e9b1c6d2f40", "revision": "2025.0",
               "title": "Reference fixture", "locale": "en", "rights_record": "oewn-2025"}
    lexpack.write_pack(path, package=package, entries=[export_oewn_pack.record(m) for m in meanings],
                       exercises=[], collections=[], sources=export_oewn_pack.sources("2026-12-31"),
                       licenses={f"LICENSES/{name}": NOTICE for name in oewn.LICENCES})


def main() -> int:
    for folder in ("valid", "invalid", "update"):
        (OUT / folder).mkdir(parents=True, exist_ok=True)
        for old in (OUT / folder).glob("*.lexpack"):
            old.unlink()

    export(ROOT / "tests/fixtures/pack_source", OUT / "valid/garden.lexpack", curriculum_distractors=False)
    reference_pack(OUT / "valid/reference.lexpack")
    files, expected = handmade()
    for name, data in files.items():
        (OUT / name).write_bytes(data)
    (OUT / "expected.json").write_text(json.dumps(expected, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(f"{len(expected)} invalid packages")
    return 0


if __name__ == "__main__":
    sys.exit(main())
