#!/usr/bin/env python3
"""Scan commits that are about to be pushed for secrets, private data and unexpected authorship.

Usage: python3 scripts/check_outgoing.py [<range>]
The default range is every commit not yet on origin/main, or all commits for a first push.
Exit status is 0 when nothing is found. Standard library only.
"""

from __future__ import annotations

import re
import subprocess
import sys

AUTHOR = "Arash Sajjadi <47760229+arashsajjadi@users.noreply.github.com>"
MAX_BLOB_BYTES = 5 * 1024 * 1024
ALLOWED_EMAIL_DOMAINS = ("users.noreply.github.com", "example.com", "example.org", "example.invalid")

PATTERNS = {
    "private key": re.compile(r"-----BEGIN (?:[A-Z ]+ )?PRIVATE KEY-----"),
    "GitHub token": re.compile(r"\b(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,})\b"),
    "AWS access key": re.compile(r"\bAKIA[0-9A-Z]{16}\b"),
    "Google API key": re.compile(r"\bAIza[0-9A-Za-z_\-]{35}\b"),
    "Hugging Face token": re.compile(r"\bhf_[A-Za-z0-9]{30,}\b"),
    "generic secret assignment": re.compile(
        r"""(?i)\b(?:api[_-]?key|secret|passwd|password|token)\b\s*[:=]\s*["'][A-Za-z0-9+/_\-]{16,}["']"""
    ),
    "local home path": re.compile(r"/home/[a-z][a-z0-9_-]+/|/Users/[A-Za-z0-9._-]+/"),
    "email address": re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"),
}
FORBIDDEN_FILES = re.compile(
    r"(?i)\.(jks|keystore|p12|pem|key|litertlm|gguf|onnx|db|db-wal|wav|pcm|lexbackup|lexsync)$"
    r"|(^|/)(local\.properties|\.env)$|Master_Prompt"
)
# The scanner's own pattern definitions, and third-party licence texts that carry authors' addresses.
CONTENT_EXEMPT = re.compile(r"^(scripts/check_outgoing\.py|LICENSE|.*/LICENSES/.*)$")
# Third-party notices are copied verbatim, addresses included; secrets in them would still be found.
ADDRESSES_ALLOWED = re.compile(r"^third_party/notices/")
# Cleared assets the build needs: check.wav is speech synthesised for this project (THIRD_PARTY_NOTICES.md).
CLEARED_FILES = {"android/app/src/main/assets/speech/check.wav"}


def git(*args: str) -> str:
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout


def outgoing_range() -> str:
    if len(sys.argv) > 1:
        return sys.argv[1]
    has_remote = subprocess.run(
        ["git", "rev-parse", "--verify", "-q", "origin/main"], capture_output=True
    ).returncode == 0
    return "origin/main..HEAD" if has_remote else "HEAD"


def main() -> int:
    findings: list[str] = []
    rng = outgoing_range()
    commits = git("rev-list", "--reverse", rng).split()
    for commit in commits:
        meta = git("show", "-s", "--format=%an <%ae>%n%cn <%ce>%n%B", commit).split("\n", 2)
        author, committer, message = meta[0], meta[1], meta[2]
        short = commit[:8]
        if author != AUTHOR or committer != AUTHOR:
            findings.append(f"{short}: unexpected author or committer")
        if re.search(r"(?im)^co-authored-by:", message):
            findings.append(f"{short}: co-author trailer in message")
        for name, pattern in PATTERNS.items():
            if pattern.search(message):
                findings.append(f"{short}: {name} in commit message")
        changed = git("diff-tree", "--root", "--no-commit-id", "-r", "--diff-filter=AMR", commit)
        for line in changed.splitlines():
            fields = line.split("\t")
            blob, path = fields[0].split()[3], fields[-1]
            if FORBIDDEN_FILES.search(path) and path not in CLEARED_FILES:
                findings.append(f"{short}: forbidden file {path}")
            size = int(git("cat-file", "-s", blob))
            if size > MAX_BLOB_BYTES:
                findings.append(f"{short}: {path} is {size} bytes")
                continue
            data = subprocess.run(["git", "cat-file", "blob", blob], check=True, capture_output=True).stdout
            if b"\0" in data[:8000] or CONTENT_EXEMPT.match(path):
                continue
            text = data.decode("utf-8", "replace")
            for name, pattern in PATTERNS.items():
                if name == "email address" and ADDRESSES_ALLOWED.match(path):
                    continue
                for match in pattern.finditer(text):
                    value = match.group(0)
                    if name == "email address" and value.split("@")[1].endswith(ALLOWED_EMAIL_DOMAINS):
                        continue
                    line_no = text.count("\n", 0, match.start()) + 1
                    findings.append(f"{short}: {name} at {path}:{line_no}")
    print(f"checked {len(commits)} commit(s) in {rng}")
    for finding in findings:
        print("  " + finding)
    print("clean" if not findings else f"{len(findings)} finding(s)")
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
