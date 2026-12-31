"""The embedded voice's English pronunciation list, built from CMUdict.

The voices skip a word the list lacks, so lesson words that CMUdict does not list as written (British and
Canadian spellings, possessives, newer compounds and names) get pronunciations derived here.
"""

from __future__ import annotations

import re

from .phonetics import split
from .text import spelling_key

# The symbols the voice models were trained on (espeak-style American English IPA).
VOWELS = {
    "AA": "ɑː", "AE": "æ", "AH": "ʌ", "AO": "ɔː", "AW": "aʊ", "AY": "aɪ", "EH": "ɛ", "ER": "ɜː",
    "EY": "eɪ", "IH": "ɪ", "IY": "iː", "OW": "oʊ", "OY": "ɔɪ", "UH": "ʊ", "UW": "uː",
}
UNSTRESSED = {"AH": "ə", "ER": "ɚ", "IY": "i"}
CONSONANTS = {
    "B": "b", "CH": "tʃ", "D": "d", "DH": "ð", "F": "f", "G": "ɡ", "HH": "h", "JH": "dʒ", "K": "k",
    "L": "l", "M": "m", "N": "n", "NG": "ŋ", "P": "p", "R": "ɹ", "S": "s", "SH": "ʃ", "T": "t",
    "TH": "θ", "V": "v", "W": "w", "Y": "j", "Z": "z", "ZH": "ʒ",
}
VOICELESS = {"P", "T", "K", "F", "TH"}
SIBILANT = {"S", "Z", "SH", "ZH", "CH", "JH"}

# British and Canadian spellings the general folding rules do not reach.
SPELLINGS = {
    "adjustor": "adjuster", "adjustors": "adjusters", "ageing": "aging", "artefact": "artifact", "cheque": "check",
    "chequing": "checking", "cosier": "cozier", "cosy": "cozy", "councillor": "councilor",
    "councillors": "councilors", "draughtier": "draftier", "draughtiest": "draftiest", "draughty": "drafty",
    "enrol": "enroll", "enrolment": "enrollment", "enrolments": "enrollments", "enrols": "enrolls",
    "fulfil": "fulfill", "fulfilment": "fulfillment", "fulfils": "fulfills", "grey": "gray",
    "instalment": "installment", "instalments": "installments", "jewellery": "jewelry", "judgement": "judgment",
    "kerb": "curb", "manoeuvre": "maneuver", "meagre": "meager", "mould": "mold", "moult": "molt", "nosey": "nosy",
    "notarise": "notarize", "notarised": "notarized", "notarises": "notarizes", "notarising": "notarizing",
    "paycheque": "paycheck", "paycheques": "paychecks", "plateaux": "plateaus", "plough": "plow",
    "practising": "practicing", "programme": "program", "programmes": "programs", "pyjamas": "pajamas",
    "sceptical": "skeptical", "skilful": "skillful", "smoulder": "smolder", "storey": "story", "storeys": "stories",
    "tyre": "tire", "tyres": "tires",
}

# Words and names CMUdict does not have, written for this project.
EXTRA = {
    "aiko": "AY1 K OW0", "amarant": "AE1 M ER0 AE2 N T", "amina": "AA0 M IY1 N AH0", "anika": "AH0 N IY1 K AH0",
    "bittern": "B IH1 T ER0 N", "boreal": "B AO1 R IY0 AH0 L", "bursary": "B ER1 S ER0 IY0",
    "busker": "B AH1 S K ER0", "byelection": "B AY1 IH0 L EH2 K SH AH0 N", "café": "K AE0 F EY1",
    "chidi": "CH IY1 D IY0", "cliché": "K L IY0 SH EY1", "decarbonize": "D IY0 K AA1 R B AH0 N AY2 Z",
    "divya": "D IH1 V Y AH0", "empathic": "EH0 M P AE1 TH IH0 K", "farid": "F AA0 R IY1 D", "femi": "F EH1 M IY0",
    "fi": "F AY1", "guarantor": "G EH2 R AH0 N T AO1 R", "imani": "IH0 M AA1 N IY0",
    "invigilate": "IH0 N V IH1 JH AH0 L EY2 T", "invigilator": "IH0 N V IH1 JH AH0 L EY2 T ER0",
    "iqaluit": "IH0 K AE1 L UW0 IH0 T", "kelowna": "K AH0 L OW1 N AH0", "kiran": "K IH1 R AH0 N",
    "kwame": "K W AA1 M EY0", "liaise": "L IY0 EY1 Z", "lunenburg": "L UW1 N AH0 N B ER2 G",
    "marrowby": "M AE1 R OW0 B IY0", "meena": "M IY1 N AH0", "moncton": "M AH1 NG K T AH0 N", "mp": "EH2 M P IY1",
    "ngozi": "N G OW1 Z IY0", "nia": "N IY1 AH0", "nobuhle": "N OW0 B UW1 L EY0", "nocturne": "N AA1 K T ER0 N",
    "noor": "N UH1 R", "notarize": "N OW1 T ER0 AY2 Z", "okafor": "OW0 K AA1 F AO0 R",
    "okanagan": "OW2 K AH0 N AA1 G AH0 N", "ombudsman": "AA1 M B AH0 D Z M AH0 N",
    "ombudsmen": "AA1 M B AH0 D Z M AH0 N", "ombudsperson": "AA1 M B AH0 D Z P ER2 S AH0 N",
    "omelette": "AA1 M L AH0 T", "osei": "OW0 S EY1", "paddler": "P AE1 D AH0 L ER0",
    "permafrost": "P ER1 M AH0 F R AO2 S T", "pesto": "P EH1 S T OW0", "priti": "P R IY1 T IY0",
    "priya": "P R IY1 Y AH0", "québec": "K W AH0 B EH1 K", "repurpose": "R IY0 P ER1 P AH0 S",
    "résumé": "R EH1 Z AH0 M EY2", "samosa": "S AH0 M OW1 S AH0", "smoothie": "S M UW1 DH IY0",
    "spelt": "S P EH1 L T", "spindly": "S P IH1 N D L IY0", "spoilt": "S P OY1 L T", "syllabi": "S IH1 L AH0 B AY2",
    "tamarack": "T AE1 M ER0 AE2 K", "tangy": "T AE1 NG IY0", "tofino": "T OW0 F IY1 N OW0",
    "toucan": "T UW1 K AE2 N", "touristy": "T UH1 R IH0 S T IY0", "tourtière": "T UH2 R T Y EH1 R", "wi": "W AY1",
    "yara": "Y AA1 R AH0", "yuki": "Y UW1 K IY0", "yusuf": "Y UW1 S AH0 F",
}

# Words written as one that CMUdict only lists in two parts.
COMPOUNDS = {
    "".join(pair.split("-")): tuple(pair.split("-"))
    for pair in (
        "amber-lock audio-book back-country back-order band-mates birch-view car-fill cat-tails cedar-line "
        "chicken-pox counter-argument counter-example counter-product course-work cross-wind cyber-attack "
        "door-frame eaves-trough extra-curriculum fern-hollow foot-bridge green-washing harbor-view "
        "hearth-board heat-wave kam-loops larch-field linden-wood live-stream mill-brook on-ramp over-flown "
        "physio-therapist pine-crest play-group quill-field sea-bird sheep-dog short-list snow-bank "
        "sound-proof sour-dough step-brother street-light sugar-coat thistle-wood time-keeping "
        "touch-screen wait-list week-night window-sill"
    ).split()
}
COMPOUNDS["harbourview"] = ("harbor", "view")

PREFIXES = {"re": "R IY0", "un": "AH0 N", "de": "D IY0"}


def espeak_ipa(arpabet: str) -> str:
    """The pronunciation as one space-separated symbol per code point, as the voice lexicon expects.

    Only primary stress is marked, and T stays t where Americans would tap it ("city"): CMUdict's secondary
    stress differs from the eSpeak data the voices learned from, and both marking it and tapping T made a
    voice less intelligible (tools/speech-eval).
    """
    phones = arpabet.split()
    bases = [split(p) for p in phones]
    symbols: list[str] = []
    for index, (base, stress) in enumerate(bases):
        if base in VOWELS:
            symbol = UNSTRESSED[base] if stress == 0 and base in UNSTRESSED else VOWELS[base]
            if base == "AO" and index + 1 < len(bases) and bases[index + 1][0] == "R":
                symbol = "oː"
            symbols.append(("ˈ" if stress == 1 else "") + symbol)
        else:
            symbols.append(CONSONANTS[base])
    return " ".join("".join(symbols))


class Derivations:
    """CMUdict look-up with fall-backs, for words the dictionary does not list as written."""

    def __init__(self, cmudict: dict[str, list[str]]):
        self.cmudict = cmudict
        self.folded: dict[str, str] = {}
        for word in sorted(cmudict):
            self.folded.setdefault(spelling_key(word), cmudict[word][0])

    def pronounce(self, word: str) -> tuple[str, str] | None:
        """(ARPAbet, how it was found), or None."""
        return self._listed(word) or self._possessive(word) or self._inflected(word) or self._prefixed(word)

    def _listed(self, word: str) -> tuple[str, str] | None:
        if word in EXTRA:
            return EXTRA[word], "project"
        if word in COMPOUNDS:
            first, second = (self._listed(part) for part in COMPOUNDS[word])
            if first and second:  # The first part keeps the main stress: "FOOTbridge".
                return f"{first[0]} {second[0].replace('1', '2')}", "compound"
        if word in self.cmudict:
            return self.cmudict[word][0], "cmudict"
        american = SPELLINGS.get(word)
        if american:
            found = self._listed(american) or self._inflected(american)
            return (found[0], "spelling") if found else None
        if found := self.folded.get(spelling_key(word)):
            return found, "spelling"
        return None

    def _possessive(self, word: str) -> tuple[str, str] | None:
        if match := re.fullmatch(r"(.+?)('s|s')", word):
            base = match[1] if match[2] == "'s" else match[1] + "s"
            found = self._listed(base) or self._inflected(base)
            if found:
                return (found[0] if match[2] == "s'" else _with_s(found[0])), "possessive"
        return None

    def _inflected(self, word: str) -> tuple[str, str] | None:
        """Regular endings on a listed word: plurals, past and -ing forms, comparatives and adverbs."""
        for ending, stems, add in (
            ("s", ("", ), _with_s), ("es", ("", ), _with_s), ("ies", ("y",), _with_s),
            ("ed", ("", "e"), _with_ed), ("ied", ("y",), _with_ed),
            ("ing", ("", "e"), lambda p: f"{p} IH0 NG"),
            ("er", ("", "e"), lambda p: f"{p} ER0"), ("ier", ("y",), lambda p: f"{p} ER0"),
            ("est", ("", "e"), lambda p: f"{p} AH0 S T"), ("iest", ("y",), lambda p: f"{p} AH0 S T"),
            ("ly", ("",), lambda p: f"{p} L IY0"), ("ily", ("y",), lambda p: f"{p} AH0 L IY0"),
            ("ness", ("",), lambda p: f"{p} N AH0 S"), ("iness", ("y",), lambda p: f"{p} IY0 N AH0 S"),
        ):
            if not word.endswith(ending) or len(word) - len(ending) < 3:
                continue
            stem = word[: -len(ending)]
            candidates = [stem + suffix for suffix in stems]
            if ending in ("ed", "ing", "er", "est") and len(stem) > 3 and stem[-1] == stem[-2]:
                candidates.append(stem[:-1])  # "ramped" is "ramp" + "ed"; "rubbed" is "rub" + "bed".
            for base in candidates:
                if found := self._listed(base):
                    return add(found[0]), "inflection"
        return None

    def _prefixed(self, word: str) -> tuple[str, str] | None:
        for prefix, sounds in PREFIXES.items():
            rest = word[len(prefix):]
            if word.startswith(prefix) and len(rest) >= 4:
                if found := self._listed(rest) or self._inflected(rest):
                    return f"{sounds} {found[0]}", "prefix"
        return None


def _with_s(arpabet: str) -> str:
    last = split(arpabet.split()[-1])[0]
    suffix = "IH0 Z" if last in SIBILANT else "S" if last in VOICELESS else "Z"
    return f"{arpabet} {suffix}"


def _with_ed(arpabet: str) -> str:
    last = split(arpabet.split()[-1])[0]
    suffix = "IH0 D" if last in ("T", "D") else "T" if last in VOICELESS or last in ("S", "SH", "CH") else "D"
    return f"{arpabet} {suffix}"


# Words CMUdict stresses as if said alone, which are unstressed inside a sentence.
UNSTRESSED_WORDS = frozenset(
    "am and are as at for from he if is it its of or she than the their they to was we were with you your".split()
)
# Listed last, so they win over the dictionary entry: the article, not the letter, before a consonant or vowel.
IN_SENTENCE = {"a": "ɐ", "an": "ɐ n"}


_POS_SUFFIX = {"noun": "qxn", "verb": "qxv", "adjective": "qxa", "adverb": "qxr"}


def heteronyms(table: dict[str, str], words: list[tuple[str, str | None, str | None]]) -> list[tuple[str, str, str, str]]:
    """(lemma, part of speech, token, ARPAbet) for each word whose sense is not said as its spelling is by default.

    The voices read a spelling one way, so the app reads the token instead when it knows the sense.
    """
    found = []
    for lemma, pos, arpabet in sorted(set(words), key=lambda w: (w[0], w[1] or "")):
        word = lemma.lower()
        if not arpabet or "|" in arpabet or not re.fullmatch(r"[a-z]+", word) or pos not in _POS_SUFFIX:
            continue
        if word in table and espeak_ipa(table[word]) != espeak_ipa(arpabet):
            found.append((word, pos, word + _POS_SUFFIX[pos], arpabet))
    return found


def lexicon(table: dict[str, str]) -> str:
    """The voice's pronunciation list for [word -> ARPAbet]."""
    header = "# Pronunciations from CMUdict (BSD-2-Clause) in the voice models' IPA.\n"
    lines = [header]
    for word, arpabet in sorted(table.items()):
        ipa = espeak_ipa(arpabet)
        lines.append(f"{word} || {ipa.replace('ˈ ', '') if word in UNSTRESSED_WORDS else ipa}\n")
    lines += [f"{word} || {ipa}\n" for word, ipa in IN_SENTENCE.items()]
    return "".join(lines)
