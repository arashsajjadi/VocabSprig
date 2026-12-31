"""The catalogue version the app compares.

    python3 -m unittest discover -s dataset-builder/tests
"""

from __future__ import annotations

import pathlib
import sqlite3
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))

from vsbuild import database  # noqa: E402


def built(identity: str, value: str = "mitigate") -> str:
    db = sqlite3.connect(":memory:")
    db.execute("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
    db.execute("INSERT INTO room_master_table VALUES (42, ?)", (identity,))
    db.execute("CREATE TABLE word (lemma TEXT)")
    db.execute("INSERT INTO word VALUES (?)", (value,))
    try:
        return database.digest(db)
    finally:
        db.close()


class Digest(unittest.TestCase):
    def test_a_schema_change_or_a_content_change_changes_the_version(self):
        self.assertEqual(built("a"), built("a"))
        self.assertNotEqual(built("a"), built("b"))
        self.assertNotEqual(built("a"), built("a", "alleviate"))


if __name__ == "__main__":
    unittest.main()
