"""The embedded voice's English pronunciation list, built from CMUdict.

The voices skip a word the list lacks, so lesson words that CMUdict does not list as written (British and
Canadian spellings, possessives, newer compounds and names) get pronunciations derived here.
"""

from __future__ import annotations

import pathlib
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
    "adjustor": "adjuster", "adjustors": "adjusters", "ageing": "aging", "aggrandisement": "aggrandizement",
    "appal": "appall", "artefact": "artifact", "cheque": "check", "chequing": "checking", "cosier": "cozier",
    "cosy": "cozy", "councillor": "councilor", "councillors": "councilors", "draughtier": "draftier",
    "draughtiest": "draftiest", "draughty": "drafty", "enrol": "enroll", "enrolment": "enrollment",
    "enrolments": "enrollments", "enrols": "enrolls", "fulfil": "fulfill", "fulfilment": "fulfillment",
    "fulfils": "fulfills", "grey": "gray", "instalment": "installment", "instalments": "installments",
    "jewellery": "jewelry", "judgement": "judgment", "kerb": "curb", "manoeuvre": "maneuver", "meagre": "meager",
    "mould": "mold", "moult": "molt", "nosey": "nosy", "notarise": "notarize", "notarised": "notarized",
    "notarises": "notarizes", "notarising": "notarizing", "paycheque": "paycheck", "paycheques": "paychecks",
    "plateaux": "plateaus", "plough": "plow", "practising": "practicing", "programme": "program",
    "programmes": "programs", "pyjamas": "pajamas", "recognisable": "recognizable", "sautéing": "sauteing",
    "sceptical": "skeptical", "skilful": "skillful", "smoulder": "smolder", "storey": "story", "storeys": "stories",
    "sulphuric": "sulfuric", "tyre": "tire", "tyres": "tires", "verandah": "veranda",
}

# Words and names CMUdict does not have.
EXTRA = dict(
    line.split("\t") for line in (pathlib.Path(__file__).parent.parent / "content/pronunciations.tsv")
    .read_text(encoding="utf-8").splitlines() if line and not line.startswith("#")
)

# Words written as one that CMUdict only lists in two parts.
COMPOUNDS = {
    "".join(pair.split("-")): tuple(pair.split("-"))
    for pair in (
        "amber-lock audio-book back-country back-flip back-order band-mates bed-sheets bio-fuel birch-view "
        "brick-work brush-stroke car-fill cat-tails cedar-line chat-bot check-sum chicken-pox "
        "counter-argument counter-example counter-product course-work cross-wind crypto-currency cyber-attack "
        "cyber-crime cyber-security deep-fake door-frame dragon-flies dust-pan ear-buds eaves-trough "
        "eco-tourism end-notes extra-curriculum fan-base fern-hollow foot-bridge fund-raise global-tech "
        "glove-box green-washing hand-washing harbor-view hearth-board heat-wave house-keep house-plants "
        "jaw-line kam-loops larch-field launch-pad linden-wood live-stream lock-box lunch-box mill-brook "
        "on-ramp over-flown over-think pay-wall photo-shoot physio-therapist pillow-case pine-crest "
        "play-group plot-line post-paid quill-field ring-tone roof-line root-stock sand-castle sea-bird "
        "sea-wall sheep-dog short-list smart-watch snow-bank snow-melt sound-proof sound-stage sour-dough "
        "step-brother street-light street-wear stunt-man sugar-coat sun-bathers super-bugs task-bar "
        "thistle-wood time-keeping time-sheet tool-kit touch-screen wait-list week-night white-board "
        "wind-proof window-sill wine-makers zoo-keeper "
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
