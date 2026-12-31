"""Counting and packaging Open English WordNet, on a tiny made-up release with the same layout.

    python3 -m unittest discover -s dataset-builder/tests
"""

from __future__ import annotations

import hashlib
import json
import pathlib
import sys
import tempfile
import unittest
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import count_oewn  # noqa: E402
import export_oewn_pack  # noqa: E402
from vsbuild import oewn  # noqa: E402


def release(folder: pathlib.Path, extra: dict[str, str] | None = None) -> dict[str, str]:
    """Write a download folder and return the digests of its files."""
    entries = {
        "carry out": {"v": {"sense": [{"id": "carry_out%2:36:00::", "synset": "01-v"}]}},
        "plan": {
            "n": {"form": [], "sense": [{"id": "plan%1:09:00::", "synset": "02-n"}]},
            "v": {"form": ["planned"], "sense": [{"id": "plan%2:31:00::", "synset": "03-v"}]},
        },
        "Canada goose": {"n": {"sense": [{"id": "canada_goose%1:05:00::", "synset": "04-n"}]}},
        "tag": {"n-1": {"sense": [{"id": "tag%1:00:00::", "synset": "05-n"}]}},
    }
    synsets = {
        "01-v": {"definition": ["pursue to a conclusion"], "example": ["She carries out the plan."],
                 "partOfSpeech": "v"},
        "02-n": {"definition": ["a series of steps"], "partOfSpeech": "n",
                 "example": ["They drew up a plan.", "a scheme that uses another word"]},
        "03-v": {"definition": ["have the will to do"], "partOfSpeech": "v",
                 "example": [{"source": "x", "text": "I planned to leave."}]},
        "04-n": {"definition": ["a <b>marked up</b> definition"], "partOfSpeech": "n"},
        "05-n": {"definition": ["a small label"], "partOfSpeech": "n", "example": ["Read the tags."]},
    }
    with zipfile.ZipFile(folder / oewn.ARCHIVE, "w") as archive:
        archive.writestr("entries-c.json", json.dumps(entries))
        archive.writestr("noun.Tops.json", json.dumps(synsets))
        archive.writestr("frames.json", "{}")
        for name, text in (extra or {}).items():
            archive.writestr(name, text)
    for name in oewn.LICENCES:
        (folder / name).write_text(f"licence text of {name}\n", encoding="utf-8")
    return {name: hashlib.sha256((folder / name).read_bytes()).hexdigest() for name in (oewn.ARCHIVE, *oewn.LICENCES)}


class OewnPack(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.folder = pathlib.Path(self.temp.name)

    def test_exports_a_lookup_only_package_with_its_licences(self):
        pinned = release(self.folder)
        out = self.folder / "reference.lexpack"
        report = export_oewn_pack.export(self.folder, out, pinned=pinned)
        self.assertEqual(report["entries"], 4)
        self.assertEqual(report["skipped"], {"unsafe or too long": 1})
        with zipfile.ZipFile(out) as archive:
            entries = [json.loads(line) for line in archive.read("entries.jsonl").splitlines()]
            sources = json.loads(archive.read("sources.json"))["sources"]
            self.assertIn("LICENSES/WNDB_License.txt", archive.namelist())
            self.assertEqual(archive.read("exercises.jsonl"), b"")
        by_id = {e["sense_id"]: e for e in entries}
        self.assertEqual({e["quality"] for e in entries}, {"raw"})
        self.assertEqual(by_id["carry_out%2:36:00::"]["kind"], "phrase")
        self.assertEqual([x["text"] for x in by_id["carry_out%2:36:00::"]["examples"]], ["She carries out the plan."])
        self.assertEqual([x["text"] for x in by_id["plan%1:09:00::"]["examples"]], ["They drew up a plan."])
        self.assertEqual(by_id["plan%2:31:00::"]["examples"][0]["text"], "I planned to leave.")
        self.assertEqual({s["classification"] for s in sources}, {"separate licensed supplement"})

    def test_options_change_the_revision(self):
        pinned = release(self.folder)
        report = export_oewn_pack.export(self.folder, self.folder / "a.lexpack", pinned=pinned, limit=1)
        self.assertEqual((report["revision"], report["entries"]), ("2025.0-first1", 1))
        report = export_oewn_pack.export(self.folder, self.folder / "b.lexpack", pinned=pinned, skip_capitalised=True)
        self.assertEqual(report["revision"], "2025.0-nocaps")
        self.assertEqual(report["skipped"], {"capitalised": 1})

    def test_refuses_a_changed_download_and_unexpected_members(self):
        pinned = release(self.folder)
        with self.assertRaises(oewn.OewnError):
            export_oewn_pack.export(self.folder, self.folder / "x.lexpack",
                                    pinned={**pinned, oewn.ARCHIVE: "0" * 64})
        pinned = release(self.folder, extra={"../escape.json": "{}"})
        with self.assertRaises(oewn.OewnError):
            export_oewn_pack.export(self.folder, self.folder / "x.lexpack", pinned=pinned)
        self.assertFalse((self.folder / "x.lexpack").exists())

    def test_counts_candidates_against_the_curriculum(self):
        release(self.folder)
        meanings = oewn.load((self.folder / oewn.ARCHIVE).read_bytes())
        numbers = count_oewn.count(meanings, {("carry out", "phrasal verb"), ("plan", "noun"), ("by the way", "idiom")})
        self.assertEqual((numbers["meanings"], numbers["units"], numbers["lemmas"]), (5, 5, 4))
        self.assertEqual((numbers["curriculum_found"], numbers["curriculum_other_classes"]), (2, 1))
        self.assertEqual(numbers["with_example"], 4)

    def test_the_registry_pins_every_file_the_tools_read(self):
        self.assertEqual(set(oewn.pins()), {oewn.ARCHIVE, *oewn.LICENCES})
        self.assertTrue(all(len(digest) == 64 for digest in oewn.pins().values()))


if __name__ == "__main__":
    unittest.main()
