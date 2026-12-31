"""Accepting either regional spelling of a typed answer."""

from __future__ import annotations

import pathlib
import sys
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from vsbuild import content, exercises  # noqa: E402
from vsbuild.spellings import Spellings  # noqa: E402


class RegionalSpellings(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.spellings = Spellings.read(ROOT / "evidence" / "spelling.tsv")

    def test_either_spelling_is_accepted(self):
        for british, american in [("colour", "color"), ("organise", "organize"), ("centre", "center"),
                                  ("travelled", "traveled"), ("enrol", "enroll"), ("catalogue", "catalog")]:
            self.assertIn(american, self.spellings.accepted(british))
            self.assertIn(british, self.spellings.accepted(american))

    def test_different_words_stay_apart(self):
        for word, other in [("for", "four"), ("tired", "tyred"), ("holy", "holly"), ("meter", "metre"),
                            ("story", "storey"), ("practice", "practise"), ("check", "cheque")]:
            self.assertNotIn(other, self.spellings.accepted(word))
        for british, american in [("metres", "meters"), ("storey", "story"), ("cheque", "check")]:
            self.assertIn(american, self.spellings.accepted(british))

    def test_a_correction_never_accepts_its_own_error(self):
        entries, _ = content.read_entries(ROOT / "content" / "entries")
        entry = entries[0]
        entry.error_pair = ("I practice every day.", "I practise every day.")
        items = exercises.generate(entry, "vs.s.000000", exercises.Distractors(entries), self.spellings)
        correction = next(i for i in items if i["type"] == "E08")["payload"]
        self.assertEqual(correction["accepted"], ["I practise every day."])

    def test_each_word_of_a_sentence_may_use_either_spelling(self):
        accepted = self.spellings.accepted("The Centre organised a colour chart.")
        self.assertEqual(accepted[0], "The Centre organised a colour chart.")
        self.assertIn("The Center organised a color chart.", accepted)
        self.assertIn("The Centre organized a colour chart.", accepted)
        self.assertEqual(len(accepted), 8)


if __name__ == "__main__":
    unittest.main()
