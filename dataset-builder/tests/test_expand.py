"""Which sentences, related words and labels a machine-written entry keeps.

    python3 -m unittest discover -s dataset-builder/tests
"""

from __future__ import annotations

import pathlib
import sys
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from expand import accept  # noqa: E402

ENTRY = {"ex": ["s1", "s2"], "prac": "p", "check": ["c1", "c2"], "rev": ["r1", "r2"]}


def verdict(*bad: str) -> dict:
    sentences = [*ENTRY["ex"], ENTRY["prac"], *ENTRY["check"], *ENTRY["rev"]]
    return {"definition_ok": True, "collocations_ok": True, "sentences_ok": [s not in bad for s in sentences]}


class Accepted(unittest.TestCase):
    def test_a_good_entry_is_kept_as_written(self):
        self.assertEqual(ENTRY, accept.accepted(ENTRY, verdict()))

    def test_a_review_sentence_takes_a_failed_place(self):
        kept = accept.accepted(ENTRY, verdict("p", "c2"))
        self.assertEqual((["s1", "s2"], "r1", ["c1", "r2"], []), (kept["ex"], kept["prac"], kept["check"], kept["rev"]))

    def test_a_failed_review_sentence_is_dropped(self):
        self.assertEqual(["r2"], accept.accepted(ENTRY, verdict("r1"))["rev"])

    def test_too_few_good_sentences_or_a_bad_definition_leave_the_word_out(self):
        self.assertIsNone(accept.accepted(ENTRY, verdict("s1", "c1", "r1")))
        self.assertIsNone(accept.accepted(ENTRY, verdict() | {"definition_ok": False}))
        self.assertIsNone(accept.accepted(ENTRY, verdict() | {"sentences_ok": [True] * 6}))


class Labels(unittest.TestCase):
    def test_only_wordnet_synonyms_of_the_chosen_meaning_are_kept(self):
        row = {"lemma": "tonne", "pos": "noun", "forms": [], "variants": [], "senses": [{"definition": "d"}]}
        written = {
            "useful": True, "sense": 1, "forms": [], "definition": "a unit of weight of 1000 kilograms",
            "study": ["The truck carried a full tonne of sand today.", "Each tonne of paper saves a lot of timber."],
            "practice": "A single tonne of plastic can last for years.",
            "checks": ["The ship took twenty tonnes of grain on board.", "They recycle one tonne of glass each week."],
            "review": [], "collocations": ["metric tonne", "load sth by the tonne"], "synonyms": ["metric ton", "kilo"],
            "register": "neutral", "topics": ["science"], "tags": [],
        }
        entry = accept.entry_of(row, written, {"tonne", "metric ton", "t"})
        self.assertEqual(["metric ton"], entry["syn"])
        self.assertEqual("load something by the {tonne}", entry["col"][1])
        self.assertNotIn("syn", accept.entry_of(row, written, set()))

    def test_a_register_label_needs_the_second_model_to_agree(self):
        entry = {"w": "hereby", "reg": "formal"}
        self.assertEqual(entry, accept.with_confirmed_register(entry, "formal"))
        self.assertEqual({"w": "hereby"}, accept.with_confirmed_register(entry, "neutral"))
        self.assertEqual({"w": "hereby"}, accept.with_confirmed_register(entry, None))


if __name__ == "__main__":
    unittest.main()
