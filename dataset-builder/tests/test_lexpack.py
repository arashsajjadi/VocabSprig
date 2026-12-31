"""The package format: schemas, the exporter and the committed fixtures.

    python3 -m unittest discover -s dataset-builder/tests
"""

from __future__ import annotations

import json
import pathlib
import shutil
import sys
import tempfile
import unittest
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
sys.path.insert(0, str(ROOT / "tests"))

import export_lexpack  # noqa: E402
import make_lexpack_fixtures  # noqa: E402
from vsbuild import lexpack, schema  # noqa: E402

FIXTURES = ROOT / "tests/fixtures/lexpack"
SOURCE = ROOT / "tests/fixtures/pack_source"


def read_jsonl(archive: zipfile.ZipFile, name: str) -> list[dict]:
    return [json.loads(line) for line in archive.read(name).decode("utf-8").splitlines()]


class SchemaChecker(unittest.TestCase):
    def test_refuses_keywords_it_cannot_check(self):
        with self.assertRaises(ValueError):
            schema.errors({}, {"type": "object", "oneOf": []})

    def test_reports_types_ranges_and_unknown_fields(self):
        rules = {"type": "object", "additionalProperties": False, "required": ["n"],
                 "properties": {"n": {"type": "integer", "maximum": 3}}}
        self.assertEqual(schema.errors({"n": 2}, rules), [])
        self.assertTrue(schema.errors({"n": True}, rules))
        self.assertTrue(schema.errors({"n": 4}, rules))
        self.assertTrue(schema.errors({"n": 1, "extra": 0}, rules))
        self.assertTrue(schema.errors({}, rules))

    def test_every_schema_file_loads_with_supported_keywords(self):
        for path in sorted(schema.SCHEMAS.glob("*.schema.json")):
            schema.errors({}, schema.load(path.name.removesuffix(".schema.json")))


class Exporter(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.out = pathlib.Path(directory.name)

    def test_exports_a_valid_package_with_later_check_sentences_held_out(self):
        report = export_lexpack.export(SOURCE, self.out / "garden.lexpack", curriculum_distractors=False)
        self.assertEqual(report["rejected"], [])
        self.assertEqual(report["entries"], 10)
        self.assertEqual(lexpack.check(self.out / "garden.lexpack"), [])
        with zipfile.ZipFile(self.out / "garden.lexpack") as archive:
            entries = read_jsonl(archive, "entries.jsonl")
            exercises = read_jsonl(archive, "exercises.jsonl")
        held_out = {x["text"] for e in entries for x in e["examples"] if x["role"] == "evaluation"}
        practice = [x for x in exercises if x["purpose"] == "practice"]
        self.assertFalse(held_out & {x.get("text") for x in practice} | held_out & {x.get("audio") for x in practice})
        self.assertLessEqual({"meaning_in_context", "definition_recall", "delayed_recall"},
                             {x["type"] for x in exercises})

    def test_the_same_sources_give_the_same_bytes(self):
        for name in ("a.lexpack", "b.lexpack"):
            export_lexpack.export(SOURCE, self.out / name, curriculum_distractors=False)
        self.assertEqual((self.out / "a.lexpack").read_bytes(), (self.out / "b.lexpack").read_bytes())

    def test_leaves_out_and_reports_entries_that_fail_a_gate(self):
        source = self.out / "source"
        shutil.copytree(SOURCE, source)
        meta = json.loads((source / "pack.json").read_text(encoding="utf-8"))
        meta["licenses"] = {k: str((SOURCE / v).resolve()) for k, v in meta["licenses"].items()}
        (source / "pack.json").write_text(json.dumps(meta), encoding="utf-8")
        entries = (source / "entries/garden.jsonl").read_text(encoding="utf-8").splitlines()
        broken = json.loads(entries[0])
        broken["def"] = "a trellis that climbing plants grow up"  # the definition gives the word away
        entries[0] = json.dumps(broken)
        (source / "entries/garden.jsonl").write_text("\n".join(entries) + "\n", encoding="utf-8")

        report = export_lexpack.export(source, self.out / "out.lexpack", curriculum_distractors=False)
        self.assertEqual([r["key"] for r in report["rejected"]], ["trellis.noun.1"])
        self.assertEqual(report["entries"], 9)
        self.assertEqual(report["missingFromCollections"], ["community-garden: trellis.noun.1"])

    def test_writes_nothing_without_a_valid_entry(self):
        source = self.out / "source"
        shutil.copytree(SOURCE, source)
        (source / "entries/garden.jsonl").write_text("", encoding="utf-8")
        with self.assertRaises(export_lexpack.ExportError):
            export_lexpack.export(source, self.out / "none.lexpack", curriculum_distractors=False)
        self.assertFalse((self.out / "none.lexpack").exists())


class CommittedFixtures(unittest.TestCase):
    def test_match_their_generator(self):
        files, expected = make_lexpack_fixtures.handmade()
        for name, data in files.items():
            self.assertEqual((FIXTURES / name).read_bytes(), data, f"{name}: rerun make_lexpack_fixtures.py")
        self.assertEqual(json.loads((FIXTURES / "expected.json").read_text(encoding="utf-8")), expected)

    def test_valid_packages_satisfy_the_schemas(self):
        for path in [*FIXTURES.glob("valid/*.lexpack"), FIXTURES / "update/linked.lexpack"]:
            self.assertEqual(lexpack.check(path), [], path.name)

    def test_the_checker_notices_a_damaged_package(self):
        self.assertTrue(lexpack.check(FIXTURES / "invalid/digest_mismatch.lexpack"))
        self.assertTrue(lexpack.check(FIXTURES / "invalid/duplicate_key.lexpack"))


if __name__ == "__main__":
    unittest.main()
