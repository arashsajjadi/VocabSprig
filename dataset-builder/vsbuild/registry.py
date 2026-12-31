"""Stable identifiers. An ID is assigned once per authoring key and never reused or derived from text."""

from __future__ import annotations

import hashlib
import json
import pathlib
from dataclasses import dataclass

PREFIX = {"sense": "vs.s.", "lexeme": "vs.l.", "passage": "vs.p.", "task": "vs.t."}
HEADER = "# kind\tkey\tid\tcontent_hash\trevision\n"


def content_hash(value: object) -> str:
    text = json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]


@dataclass
class Record:
    kind: str
    key: str
    id: str
    hash: str
    revision: int


class Registry:
    def __init__(self, path: pathlib.Path):
        self.path = path
        self.records: dict[tuple[str, str], Record] = {}
        if path.exists():
            for line in path.read_text(encoding="utf-8").splitlines():
                if not line or line.startswith("#"):
                    continue
                kind, key, identifier, digest, revision = line.split("\t")
                self.records[(kind, key)] = Record(kind, key, identifier, digest, int(revision))
        ids = [r.id for r in self.records.values()]
        if len(ids) != len(set(ids)):
            raise ValueError("registry contains a duplicate id")

    def get(self, kind: str, key: str) -> Record | None:
        return self.records.get((kind, key))

    def require(self, kind: str, key: str, digest: str) -> Record:
        record = self.get(kind, key)
        if record is None or record.hash != digest:
            raise LookupError(f"{kind} {key} is new or changed; run: python3 dataset-builder/assign_ids.py")
        return record

    def upsert(self, kind: str, key: str, digest: str) -> Record:
        record = self.get(kind, key)
        if record is None:
            used = [int(r.id.rsplit(".", 1)[1]) for r in self.records.values() if r.kind == kind]
            record = Record(kind, key, f"{PREFIX[kind]}{max(used, default=0) + 1:06d}", digest, 1)
            self.records[(kind, key)] = record
        elif record.hash != digest:
            record.hash, record.revision = digest, record.revision + 1
        return record

    def save(self) -> None:
        lines = [
            f"{r.kind}\t{r.key}\t{r.id}\t{r.hash}\t{r.revision}\n"
            for r in sorted(self.records.values(), key=lambda r: (r.kind, r.id))
        ]
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.path.write_text(HEADER + "".join(lines), encoding="utf-8")
