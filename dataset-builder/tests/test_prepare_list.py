"""The desktop workflow for large word lists.

    python3 -m unittest discover -s dataset-builder/tests
"""

from __future__ import annotations

import csv
import json
import pathlib
import shutil
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import export_lexpack  # noqa: E402
import prepare_list  # noqa: E402

GARDEN = ROOT / "tests/fixtures/pack_source/entries"


class PrepareList(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.folder = pathlib.Path(temp.name)

    def test_every_row_has_one_status_and_the_rows_add_up(self):
        source = self.folder / "my_list.csv"
        source.write_text(
            "\ufeffword,pos,meaning\nmitigate,,\nmitigates,v,\naddress,,\n\"a, b\",,\nquorvex,n,a tool\n123,,\n",
            encoding="utf-8",
        )
        out = self.folder / "out"
        report = prepare_list.prepare(source, out, "My list")
        self.assertEqual(
            [report[s] for s in ("rows", "matched", "duplicate", "ambiguous", "invalid", "new")], [6, 1, 1, 1, 1, 2],
        )
        with (out / "report.csv").open(encoding="utf-8", newline="") as stream:
            rows = list(csv.DictReader(stream))
        self.assertEqual(rows[1]["status"], "duplicate")
        self.assertGreater(len(rows[2]["curriculum keys"].split()), 1)
        items = json.loads((out / "collections.json").read_text(encoding="utf-8"))[0]["items"]
        self.assertEqual(items[-1], "quorvex.noun.1")
        drafts = (out / "entries/drafts.jsonl").read_text(encoding="utf-8").splitlines()
        self.assertTrue(all(line.startswith("// ") for line in drafts))
        self.assertEqual(json.loads(drafts[-1][3:])["def"], "a tool")

    def test_completed_drafts_become_a_package(self):
        source = self.folder / "list.txt"
        source.write_text("mitigate\ntrellis (n)\n", encoding="utf-8")
        out = self.folder / "out"
        prepare_list.prepare(source, out, "Garden")
        # Completing a draft here means replacing it with the authored entry for the same word.
        shutil.copy(next(GARDEN.glob("*.jsonl")), out / "entries/done.jsonl")
        report = export_lexpack.export(out, self.folder / "garden.lexpack")
        self.assertGreater(report["entries"], 0)
        self.assertEqual(report["collections"], 1)
        self.assertEqual(report["missingFromCollections"], [])


if __name__ == "__main__":
    unittest.main()
