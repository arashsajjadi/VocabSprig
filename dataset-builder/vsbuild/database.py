"""Write content.db from Room's exported schema so the app validates exactly what was compiled."""

from __future__ import annotations

import hashlib
import json
import pathlib
import sqlite3


def create(path: pathlib.Path, schema_path: pathlib.Path) -> tuple[sqlite3.Connection, int]:
    schema = json.loads(schema_path.read_text(encoding="utf-8"))["database"]
    path.parent.mkdir(parents=True, exist_ok=True)
    path.unlink(missing_ok=True)
    db = sqlite3.connect(path)
    db.execute("PRAGMA journal_mode = DELETE")
    for entity in schema["entities"]:
        table = entity["tableName"]
        db.execute(entity["createSql"].replace("${TABLE_NAME}", table))
        for index in entity.get("indices", []):
            db.execute(index["createSql"].replace("${TABLE_NAME}", table))
    for query in schema.get("setupQueries", []):
        db.execute(query)
    db.execute(f"PRAGMA user_version = {int(schema['version'])}")
    return db, schema["version"]


def insert(db: sqlite3.Connection, table: str, rows: list[dict]) -> None:
    if not rows:
        return
    columns = list(rows[0])
    names = ", ".join(f"`{c}`" for c in columns)
    marks = ", ".join("?" for _ in columns)
    db.executemany(f"INSERT INTO `{table}` ({names}) VALUES ({marks})", [[r[c] for c in columns] for r in rows])


def digest(db: sqlite3.Connection) -> str:
    """
    Hash of the logical contents and Room's schema identity, independent of page layout and SQLite version.
    The app reinstalls its catalogue when this changes, so a schema-only change must change it too.
    """
    hasher = hashlib.sha256()
    if db.execute("SELECT 1 FROM sqlite_master WHERE name = 'room_master_table'").fetchone():
        for (identity,) in db.execute("SELECT identity_hash FROM room_master_table"):
            hasher.update(identity.encode())
    tables = sorted(
        name for (name,) in db.execute("SELECT name FROM sqlite_master WHERE type = 'table'")
        if name != "room_master_table" and not name.startswith(("sqlite_", "search_"))
    )
    for table in tables:
        columns = [row[1] for row in db.execute(f"PRAGMA table_info(`{table}`)")]
        rows = db.execute(f"SELECT {', '.join(f'`{c}`' for c in columns)} FROM `{table}`").fetchall()
        hasher.update(table.encode())
        for line in sorted(json.dumps(row, ensure_ascii=False) for row in rows):
            if table == "meta" and '"content_digest"' in line:
                continue
            hasher.update(line.encode())
            hasher.update(b"\n")
    return hasher.hexdigest()


def finish(db: sqlite3.Connection) -> None:
    db.commit()
    db.execute("ANALYZE")
    db.commit()
    check = db.execute("PRAGMA integrity_check").fetchone()[0]
    if check != "ok":
        raise RuntimeError(f"integrity check failed: {check}")
    db.execute("VACUUM")
    db.close()
