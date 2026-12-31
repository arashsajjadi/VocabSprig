"""Writes evidence/spelling.tsv: American and British spellings of the same word.

Usage: python3 make_spelling_pairs.py AMERICAN_WORDS BRITISH_WORDS

A third column "from-british" marks a pair read in one direction only: the American form is accepted when
the content has the British one, never the reverse, because the American spelling is also the British
spelling of another word ("a water meter" must not become "a water metre").

The inputs are the SCOWL word lists, on Debian and Ubuntu /usr/share/dict/american-english and
british-english (packages wamerican and wbritish 2020.12.07). A pair comes from a known spelling rule and is
kept only when the British form is listed for British English and not for American English, so ordinary words
are never paired ("four" stays apart from "for").
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

# (pattern in the American form, British replacement); each occurrence is tried on its own.
RULES = [
    (r"or", "our"),
    (r"iz", "is"),
    (r"yz", "ys"),
    (r"er(?=s?$|ed$|ing$)", "re"),
    (r"r(?=ing$)", "re"),
    (r"l(?=(?:ed|ing|er|ers|or|ors|ous|y)$)", "ll"),
    (r"ll(?=(?:s|ment|ments|ful|fully|fulness)?$)", "l"),
    (r"ens(?=e[sd]?$|ing$)", "enc"),
    (r"og(?=s?$)", "ogue"),
    (r"og(?=ed$|ing$)", "ogu"),
    (r"e", "ae"),
    (r"e", "oe"),
]

# Spellings no rule reaches. Pairs whose British form means something else (tire and tyre) are left out.
IRREGULAR = [
    ("acknowledgment", "acknowledgement"), ("aging", "ageing"), ("airplane", "aeroplane"),
    ("aluminum", "aluminium"), ("artifact", "artefact"), ("cozy", "cosy"), ("donut", "doughnut"),
    ("gray", "grey"), ("jewelry", "jewellery"), ("judgment", "judgement"), ("likable", "likeable"),
    ("livable", "liveable"), ("maneuver", "manoeuvre"), ("mold", "mould"), ("mom", "mum"),
    ("movable", "moveable"), ("pajamas", "pyjamas"), ("plow", "plough"),
    ("program", "programme"), ("sizable", "sizeable"), ("skeptic", "sceptic"), ("skeptical", "sceptical"),
    ("skepticism", "scepticism"), ("specialty", "speciality"), ("sulfur", "sulphur"), ("whiskey", "whisky"),
]

# Accepted only when the content uses the British form, and added even if no rule reaches them.
FROM_BRITISH = [
    ("check", "cheque"), ("curb", "kerb"), ("draft", "draught"), ("license", "licence"), ("meter", "metre"),
    ("micrometer", "micrometre"), ("practice", "practise"), ("prize", "prise"), ("story", "storey"),
    ("tire", "tyre"),
]

# Rule matches between two different words.
NOT_PAIRS = {("mantes", "mantoes"), ("patine", "patinae"), ("snowshed", "snowshoed")}

# Regular forms of listed pairs, when the dictionaries have them.
ENDINGS = ["", "s", "d", "ed", "ing"]


def words(path: str) -> set[str]:
    text = Path(path).read_text(encoding="utf-8")
    return {w for w in text.split() if re.fullmatch(r"[a-z]+", w)}


def pairs(american: set[str], british: set[str]) -> set[tuple[str, str]]:
    found = set()
    for word in american:
        for pattern, replacement in RULES:
            for match in re.finditer(pattern, word):
                other = word[: match.start()] + replacement + word[match.end():]
                # Each pair needs one form that only its own dialect lists, so "for" never pairs with "four".
                if other in british and (other not in american or word not in british):
                    found.add((word, other))
    for us, gb in IRREGULAR + FROM_BRITISH:
        for ending in ENDINGS:
            first, second = us + ending, gb + ending
            if first in american and second in british:
                found.add((first, second))
    return found - NOT_PAIRS


def main(american: str, british: str) -> None:
    found = sorted(pairs(words(american), words(british)))
    out = Path(__file__).resolve().parent / "evidence" / "spelling.tsv"
    header = (
        "# American and British spellings, derived from the SCOWL 2020.12.07 word lists by\n"
        "# make_spelling_pairs.py. SCOWL is Copyright 2000-2011 Kevin Atkinson; see THIRD_PARTY_NOTICES.md.\n"
    )
    one_way = {(us + ending, gb + ending) for us, gb in FROM_BRITISH for ending in ENDINGS}
    lines = "".join(f"{us}\t{gb}\t{'from-british' if (us, gb) in one_way else 'both'}\n" for us, gb in found)
    out.write_text(header + lines, encoding="utf-8")
    print(f"{len(found)} pairs written to {out}")


if __name__ == "__main__":
    main(*sys.argv[1:])
