"""American and British spellings of one word, for accepting either in a typed answer.

The table is evidence/spelling.tsv, written by make_spelling_pairs.py.
"""

from __future__ import annotations

import itertools
import pathlib
import re

# A sentence with more spelling choices than this accepts each one alone and all of them together.
_MAX_COMBINED = 4


class Spellings:
    def __init__(self, pairs: list[tuple[str, str, str]] = ()) -> None:
        self._others: dict[str, list[str]] = {}
        for american, british, direction in pairs:
            self._others.setdefault(british, []).append(american)
            if direction == "both":
                self._others.setdefault(american, []).append(british)

    @classmethod
    def read(cls, path: pathlib.Path) -> "Spellings":
        lines = path.read_text(encoding="utf-8").splitlines()
        return cls([tuple(line.split("\t")) for line in lines if line and not line.startswith("#")])

    def accepted(self, answer: str) -> list[str]:
        """[answer] followed by every other spelling of it, keeping capitals."""
        parts = re.split(r"([A-Za-z]+)", answer)
        choices = []
        for index, part in enumerate(parts):
            others = self._others.get(part.lower(), []) if index % 2 else []
            if others:
                choices.append((index, [part, *(_match_case(o, part) for o in others)]))
        if not choices:
            return [answer]
        if len(choices) <= _MAX_COMBINED:
            combos = itertools.product(*(options for _, options in choices))
        else:
            originals = [options[0] for _, options in choices]
            combos = [originals, [options[1] for _, options in choices]]
            combos += [originals[:i] + [options[1]] + originals[i + 1:] for i, (_, options) in enumerate(choices)]
        found = [answer]
        for combo in combos:
            spelled = list(parts)
            for (index, _), word in zip(choices, combo):
                spelled[index] = word
            text = "".join(spelled)
            if text not in found:
                found.append(text)
        return found

    def every(self, answers: list[str]) -> list[str]:
        """All spellings of each answer, the answers' own first in their order."""
        spelled = [self.accepted(a) for a in answers]
        return list(dict.fromkeys([a[0] for a in spelled] + [other for a in spelled for other in a[1:]]))


def _match_case(word: str, like: str) -> str:
    if like.isupper() and len(like) > 1:
        return word.upper()
    return word[:1].upper() + word[1:] if like[:1].isupper() else word
