#!/usr/bin/env python3
"""Register stable IDs for new content and bump revisions for changed content.

    python3 dataset-builder/assign_ids.py
"""

from __future__ import annotations

import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from build import Content, entry_hash  # noqa: E402
from vsbuild.registry import Registry, content_hash  # noqa: E402
from vsbuild.text import lookup_key  # noqa: E402


def main() -> int:
    data = Content()
    if data.errors:
        for error in data.errors:
            print(f"error: {error}", file=sys.stderr)
        return 1
    registry = Registry(ROOT / "registry" / "ids.tsv")
    before = {key: (r.id, r.revision) for key, r in registry.records.items()}
    for entry in data.entries:
        if entry.problems:
            continue
        registry.upsert("sense", entry.key, entry_hash(entry))
        lexeme = f"{lookup_key(entry.lemma)}|{entry.pos}"
        registry.upsert("lexeme", lexeme, content_hash(lexeme))
    for _, raw in data.passages:
        registry.upsert("passage", raw["key"], content_hash(raw))
    for _, raw in [*data.tasks, *data.exam]:
        registry.upsert("task", raw["key"], content_hash(raw))
    registry.save()
    added = sum(1 for k in registry.records if k not in before)
    changed = sum(1 for k, r in registry.records.items() if k in before and before[k][1] != r.revision)
    print(f"registry: {len(registry.records)} records, {added} added, {changed} revised")
    quarantined = [e for e in data.entries if e.problems]
    for entry in quarantined:
        print(f"quarantined {entry.key} ({entry.origin}): {'; '.join(entry.problems)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
