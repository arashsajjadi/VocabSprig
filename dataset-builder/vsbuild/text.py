"""Normalisation and the {target} markup used in authored sentences."""

from __future__ import annotations

import functools
import re
import unicodedata

TARGET = re.compile(r"\{([^{}]+)\}")
TOKEN = re.compile(r"[a-z0-9]+(?:['’-][a-z0-9]+)*", re.IGNORECASE)


def nfc(value: str) -> str:
    """Unicode NFC with collapsed whitespace; display spelling and case are kept."""
    return " ".join(unicodedata.normalize("NFC", value).split())


def lookup_key(value: str) -> str:
    """Case-folded key. Apostrophe variants are unified; hyphens and spaces are kept."""
    return nfc(value).replace("’", "'").casefold()


def spelling_key(value: str) -> str:
    """Folds common Canadian, British and American spelling differences.

    Used only to compare forms of the same entry, so over-folding cannot create a wrong match.
    """
    key = lookup_key(value)
    key = re.sub(r"(?<=[a-z])is(?=(?:e|ed|es|ing|er|ers|ation|ations)\b)", "iz", key)
    key = re.sub(r"yse(?=[ds]?\b)", "yze", key)
    key = key.replace("our", "or")
    key = re.sub(r"(?<=[bt])re(?=[sd]?\b)", "er", key)
    key = re.sub(r"ll(?=(?:ed|ing|er|ers)\b)", "l", key)
    return re.sub(r"ence(?=[sd]?\b)", "ense", key)


def tokens(value: str) -> list[str]:
    return [t.replace("’", "'").casefold() for t in TOKEN.findall(value)]


def marked(sentence: str) -> tuple[str, int, int]:
    """Return (plain text, start, end) for a sentence with exactly one {target}."""
    matches = list(TARGET.finditer(sentence))
    if len(matches) != 1:
        raise ValueError(f"expected exactly one {{target}}: {sentence!r}")
    match = matches[0]
    start = match.start()
    plain = sentence[:start] + match.group(1) + sentence[match.end():]
    if "{" in plain or "}" in plain:
        raise ValueError(f"unbalanced braces: {sentence!r}")
    return plain, start, start + len(match.group(1))


def blank(sentence: str, start: int, end: int) -> str:
    return sentence[:start] + "_____" + sentence[end:]


# The catalogue has far more distinct words than the re module's own cache holds.
@functools.lru_cache(maxsize=None)
def _word(needle: str) -> re.Pattern[str]:
    return re.compile(rf"(?<![\w-]){re.escape(needle)}(?![\w-])", re.IGNORECASE)


def contains_word(haystack: str, needle: str) -> bool:
    # A plain substring test rules out almost every pair before the pattern is needed.
    return needle.lower() in haystack.lower() and _word(needle).search(haystack) is not None


def jaccard(left: str, right: str) -> float:
    a, b = set(tokens(left)), set(tokens(right))
    return len(a & b) / len(a | b) if a or b else 1.0
