"""The embedded voice's pronunciation list.

    python3 -m unittest discover -s dataset-builder/tests
"""

from __future__ import annotations

import json
import pathlib
import re
import sqlite3
import sys
import tempfile
import unicodedata
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import build  # noqa: E402
from vsbuild.speech_lexicon import Derivations, espeak_ipa, heteronyms, lexicon  # noqa: E402

SCHEMA = ROOT.parent / "android/app/schemas/com.arashsajjadi.vocabsprig.data.content.ContentDatabase/1.json"
WORD = re.compile(r"[^\W\d_]+(?:['’][^\W\d_]+)*")


class Heteronym(unittest.TestCase):
    def test_a_sense_said_unlike_its_spelling_gets_its_own_entry(self):
        table = {"permit": "P ER0 M IH1 T", "abstract": "AE1 B S T R AE2 K T"}
        words = [("permit", "noun", "P ER1 M IH2 T"), ("permit", "verb", "P ER0 M IH1 T"),
                 ("abstract", "noun", "AE1 B S T R AE0 K T"), ("cover-up", "noun", "K AH1 V ER0 | AH1 P")]
        self.assertEqual([("permit", "noun", "permitqxn", "P ER1 M IH2 T")], heteronyms(table, words))


class Conversion(unittest.TestCase):
    def test_symbols_are_separated_and_t_is_never_tapped(self):
        self.assertEqual("s ˈ ɪ t i", espeak_ipa("S IH1 T IY0"))
        self.assertEqual("h o ʊ t ˈ ɛ l", espeak_ipa("HH OW0 T EH1 L"))
        self.assertEqual("ˈ o ː ɹ", espeak_ipa("AO1 R"))
        self.assertEqual("h ˈ ɜ ː", espeak_ipa("HH ER1"))


class Listing(unittest.TestCase):
    def test_in_sentence_forms_come_last_so_they_win(self):
        lines = lexicon({"a": "AH0", "about": "AH0 B AW1 T"}).splitlines()
        self.assertEqual(["a || ə", "about || ə b ˈ a ʊ t", "a || ɐ", "an || ɐ n"], lines[1:])

    def test_little_words_are_unstressed_and_only_primary_stress_is_marked(self):
        lines = lexicon({"of": "AH1 V", "footbridge": "F UH1 T B R IH2 JH"}).splitlines()
        self.assertEqual(["footbridge || f ˈ ʊ t b ɹ ɪ d ʒ", "of || ʌ v"], lines[1:3])


class Fallbacks(unittest.TestCase):
    words = Derivations({
        "city": ["S IH1 T IY0"], "color": ["K AH1 L ER0"], "center": ["S EH1 N T ER0"], "ramp": ["R AE1 M P"],
        "drizzle": ["D R IH1 Z AH0 L"], "foot": ["F UH1 T"], "bridge": ["B R IH1 JH"], "start": ["S T AA1 R T"],
    })

    def found(self, word):
        return self.words.pronounce(word)

    def test_possessives_and_regular_endings(self):
        self.assertEqual(("S IH1 T IY0 Z", "possessive"), self.found("city's"))
        self.assertEqual(("R AE1 M P T", "inflection"), self.found("ramped"))
        self.assertEqual(("D R IH1 Z AH0 L D", "inflection"), self.found("drizzled"))
        self.assertEqual(("S T AA1 R T IH0 D", "inflection"), self.found("started"))

    def test_british_spellings_use_the_american_entry(self):
        self.assertEqual(("K AH1 L ER0", "spelling"), self.found("colour"))
        self.assertEqual(("S EH1 N T ER0", "spelling"), self.found("centre"))

    def test_only_listed_compounds_are_joined(self):
        self.assertEqual(("F UH1 T B R IH2 JH", "compound"), self.found("footbridge"))
        self.assertIsNone(self.found("bridgefoot"))


@unittest.skipUnless(build.has_fts4(), "needs an SQLite with FTS4 (use the system python3)")
class Coverage(unittest.TestCase):
    """Anything the app reads aloud has a pronunciation; refresh the evidence after adding content."""

    def test_spoken_words_are_all_covered(self):
        with tempfile.TemporaryDirectory() as directory:
            out = pathlib.Path(directory)
            self.assertEqual(0, build.build(SCHEMA, out, None))
            listed = (out / "speech/lexicon.txt").read_text(encoding="utf-8")
            covered = {line.split(" || ")[0] for line in listed.splitlines() if " || " in line}
            db = sqlite3.connect(out / "content/content.db")
            spoken = [r[0] for r in db.execute("select text from example")]
            spoken += [r[0] for r in db.execute("select lemma from lexeme")]
            for (payload,) in db.execute("select payload from exercise"):
                data = json.loads(payload)
                spoken += [data[k] for k in ("audio", "opening") if data.get(k)] + data.get("followUps", [])
            db.close()
        words = {unicodedata.normalize("NFC", w).replace("’", "'").casefold()
                 for text in spoken for w in WORD.findall(text)}
        self.assertEqual([], sorted(words - covered))


if __name__ == "__main__":
    unittest.main()
