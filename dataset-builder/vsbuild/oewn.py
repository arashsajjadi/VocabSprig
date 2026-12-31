"""Reading the pinned Open English WordNet release. The download is untrusted input: each file must match
the digest in sources/registry.json, only the expected members are read and nothing is extracted to disk."""

from __future__ import annotations

import hashlib
import io
import json
import pathlib
import re
import zipfile
from dataclasses import dataclass

REGISTRY = pathlib.Path(__file__).resolve().parents[1] / "sources" / "registry.json"
DEFAULT_DOWNLOAD = pathlib.Path.home() / ".cache/vocabsprig/sources/oewn-2025/download"
ARCHIVE = "english-wordnet-2025-json.zip"
LICENCES = ("LICENSE.md", "WNDB_License.txt")
_MEMBER = re.compile(r"(entries-[0-9a-z]|(noun|verb|adj|adv)\.[A-Za-z]+|frames)\.json")
_MAX_TOTAL = 512 * 1024 * 1024
POS = {"n": "noun", "v": "verb", "a": "adjective", "s": "adjective", "r": "adverb"}


class OewnError(Exception):
    pass


@dataclass(frozen=True)
class Meaning:
    """One word in one meaning, the unit a dictionary package stores."""

    sense_id: str
    lemma: str
    pos: str
    synset: str
    definition: str
    examples: tuple[str, ...]
    forms: tuple[str, ...]


def source_record(registry: pathlib.Path = REGISTRY) -> dict:
    sources = json.loads(registry.read_text(encoding="utf-8"))["sources"]
    return next(s for s in sources if s["id"] == "oewn")


def pins(registry: pathlib.Path = REGISTRY) -> dict[str, str]:
    return {f["name"]: f["sha256"] for f in source_record(registry)["files"]}


def read_verified(folder: pathlib.Path, name: str, pinned: dict[str, str]) -> bytes:
    path = folder / name
    try:
        data = path.read_bytes()
    except OSError as problem:
        raise OewnError(
            f"cannot read {path}: {problem.strerror}. Download the files listed in sources/registry.json first."
        ) from None
    digest = hashlib.sha256(data).hexdigest()
    if digest != pinned.get(name):
        raise OewnError(f"{name} does not match the pinned digest ({digest})")
    return data


def load(archive: bytes) -> list[Meaning]:
    """Every word-meaning pair, in a fixed order."""
    entries: list[tuple[str, str, dict]] = []
    synsets: dict[str, dict] = {}
    with zipfile.ZipFile(io.BytesIO(archive)) as zf:
        members = sorted(zf.infolist(), key=lambda i: i.filename)
        if sum(i.file_size for i in members) > _MAX_TOTAL:
            raise OewnError("the archive is larger than expected")
        for member in members:
            if not _MEMBER.fullmatch(member.filename):
                raise OewnError(f"unexpected member {member.filename!r}")
            if member.filename == "frames.json":
                continue
            data = json.loads(zf.read(member).decode("utf-8"))
            if member.filename.startswith("entries-"):
                entries += [(lemma, key, value) for lemma, by_pos in data.items() for key, value in by_pos.items()]
            else:
                synsets.update(data)

    meanings = []
    for lemma, key, value in entries:
        # Homographs are numbered ("n-1", "n-2"); the word class is the part before the number.
        pos = POS[key.split("-")[0]]
        forms = tuple(value.get("form", ()))
        for sense in value.get("sense", ()):
            synset = synsets[sense["synset"]]
            examples = tuple(e if isinstance(e, str) else e["text"] for e in synset.get("example", ()))
            meanings.append(Meaning(
                sense["id"], lemma, pos, sense["synset"], "; ".join(synset["definition"]), examples, forms,
            ))
    return meanings


def _inflections(word: str) -> set[str]:
    forms = {word, word + "s", word + "es", word + "ed", word + "d", word + "ing"}
    if word.endswith("e"):
        forms.add(word[:-1] + "ing")
    if word.endswith("y"):
        forms |= {word[:-1] + "ies", word[:-1] + "ied"}
    if len(word) > 2 and word[-1] not in "aeiouwxy" and word[-2] in "aeiou":
        forms |= {word + word[-1] + "ed", word + word[-1] + "ing"}
    return forms


def uses_word(example: str, meaning: Meaning) -> bool:
    """Synset examples often use a synonym; only those that show this word help to learn it."""
    first, _, rest = meaning.lemma.partition(" ")
    candidates = set(meaning.forms) | _inflections(meaning.lemma)
    if rest:
        candidates |= {f"{form} {rest}" for form in _inflections(first)}
    text = example.casefold()
    return any(
        re.search(rf"(?<![\w'-]){re.escape(form.casefold())}(?![\w-])", text) for form in candidates
    )
