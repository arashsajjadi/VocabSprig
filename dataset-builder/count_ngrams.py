#!/usr/bin/env python3
"""Sum one Google Books 1-gram shard (version 20200217), read decompressed from standard input.

Keeps lower-case words, with or without a part-of-speech tag, and adds their matches from 2000 on:

    curl -s URL | zcat | python3 -I dataset-builder/count_ngrams.py > shard.tsv
"""

import re
import sys

WORD = re.compile(rb"[a-z]+(?:[-'][a-z]+)*(?:_(?:NOUN|VERB|ADJ|ADV))?\Z")
FIRST_YEAR = b"2000"
YEARS = 20  # 2000 to 2019, the last year of this version
MINIMUM = 200  # Rarer forms would be noise, not evidence.


def main():
    out = sys.stdout.buffer
    for line in sys.stdin.buffer:
        key = line[: line.find(b"\t")]
        if not WORD.match(key):
            continue
        total = 0
        for field in line.rstrip(b"\n").rsplit(b"\t", YEARS)[1:]:
            year, matches, _ = field.split(b",")
            if year >= FIRST_YEAR:
                total += int(matches)
        if total >= MINIMUM:
            out.write(b"%s\t%d\n" % (key, total))


if __name__ == "__main__":
    main()
