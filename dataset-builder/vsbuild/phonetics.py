"""CMUdict ARPAbet handling: heteronym choice, IPA conversion and one-phoneme contrasts."""

from __future__ import annotations

VOWELS = {
    "AA": "ɑ", "AE": "æ", "AH": "ʌ", "AO": "ɔ", "AW": "aʊ", "AY": "aɪ", "EH": "ɛ", "ER": "ɝ",
    "EY": "eɪ", "IH": "ɪ", "IY": "i", "OW": "oʊ", "OY": "ɔɪ", "UH": "ʊ", "UW": "u",
}
CONSONANTS = {
    "B": "b", "CH": "tʃ", "D": "d", "DH": "ð", "F": "f", "G": "ɡ", "HH": "h", "JH": "dʒ", "K": "k",
    "L": "l", "M": "m", "N": "n", "NG": "ŋ", "P": "p", "R": "r", "S": "s", "SH": "ʃ", "T": "t",
    "TH": "θ", "V": "v", "W": "w", "Y": "j", "Z": "z", "ZH": "ʒ",
}
# Consonant clusters that can start an English syllable, used to place stress marks.
ONSETS = {
    "P L", "P R", "P Y", "B L", "B R", "B Y", "T R", "T W", "D R", "D W", "K L", "K R", "K W", "K Y",
    "G L", "G R", "G W", "F L", "F R", "F Y", "TH R", "SH R", "S P", "S T", "S K", "S M", "S N", "S L",
    "S W", "M Y", "V Y", "HH Y", "S P L", "S P R", "S T R", "S K R", "S K W",
}


def split(phoneme: str) -> tuple[str, int | None]:
    if phoneme[-1].isdigit():
        return phoneme[:-1], int(phoneme[-1])
    return phoneme, None


def choose(pronunciations: list[str], pos: str) -> str:
    """Pick a CMUdict variant by part of speech: nouns stress early, verbs late (re-cord, ob-ject)."""
    if len(pronunciations) == 1 or pos not in ("noun", "verb"):
        return pronunciations[0]

    def stressed_syllable(value: str) -> int:
        stresses = [split(p)[1] for p in value.split() if split(p)[1] is not None]
        return stresses.index(1) if 1 in stresses else 0

    chooser = min if pos == "noun" else max
    return chooser(pronunciations, key=stressed_syllable)


def to_ipa(arpabet: str) -> str:
    """IPA with primary and secondary stress marks placed before the syllable onset."""
    words = []
    for word in arpabet.split(" | "):
        phones = word.split()
        symbols: list[str] = []
        for index, phone in enumerate(phones):
            base, stress = split(phone)
            if base in VOWELS:
                if base == "AH" and stress == 0:
                    symbols.append("ə")
                elif base == "ER" and stress == 0:
                    symbols.append("ɚ")
                else:
                    symbols.append(VOWELS[base])
                if stress in (1, 2) and sum(1 for p in phones if split(p)[0] in VOWELS) > 1:
                    start = _onset_start(phones, index)
                    symbols.insert(start, "ˈ" if stress == 1 else "ˌ")
            else:
                symbols.append(CONSONANTS[base])
        words.append("".join(symbols))
    return " ".join(words)


def _onset_start(phones: list[str], vowel_index: int) -> int:
    """Index (in symbols, which align with phones plus earlier stress marks) where the syllable begins."""
    start = vowel_index
    while start > 0 and split(phones[start - 1])[0] not in VOWELS:
        cluster = " ".join(split(p)[0] for p in phones[start - 1:vowel_index])
        if start - 1 < vowel_index - 1 and cluster not in ONSETS:
            break
        start -= 1
    if start > 0 and all(split(p)[0] not in VOWELS for p in phones[:start]):
        start = 0
    marks_before = sum(1 for p in phones[:start] if (split(p)[1] or 0) in (1, 2))
    return start + marks_before


def one_phoneme_apart(left: str, right: str) -> tuple[str, str] | None:
    """The single differing phoneme pair if two pronunciations are a minimal pair."""
    a = [split(p)[0] for p in left.split()]
    b = [split(p)[0] for p in right.split()]
    if len(a) != len(b):
        return None
    differences = [(x, y) for x, y in zip(a, b) if x != y]
    return differences[0] if len(differences) == 1 else None
