#!/usr/bin/env python3
"""Runs a command and records its peak GPU and resident memory, sampled twice a second.

    python3 -I tools/tutor-eval/measure.py [--with PID] OUT.json -- COMMAND...

--with adds another process tree, such as the server a client talks to. Appends one record to OUT.json.
"""

from __future__ import annotations

import argparse
import json
import pathlib
import subprocess
import sys
import time


def tree(roots: list[int]) -> set[int]:
    children: dict[int, list[int]] = {}
    for stat in pathlib.Path("/proc").glob("[0-9]*/stat"):
        try:
            fields = stat.read_text().rsplit(")", 1)[1].split()
        except OSError:
            continue
        children.setdefault(int(fields[1]), []).append(int(stat.parent.name))
    found, queue = set(), list(roots)
    while queue:
        pid = queue.pop()
        found.add(pid)
        queue += children.get(pid, [])
    return found


def resident_mib(pid: int) -> int:
    try:
        for line in pathlib.Path(f"/proc/{pid}/status").read_text().splitlines():
            if line.startswith("VmRSS:"):
                return int(line.split()[1]) // 1024
    except OSError:
        pass
    return 0


def gpu_mib() -> dict[int, int]:
    out = subprocess.run(
        ["nvidia-smi", "--query-compute-apps=pid,used_gpu_memory", "--format=csv,noheader,nounits"],
        capture_output=True, text=True,
    ).stdout
    used: dict[int, int] = {}
    for line in out.splitlines():
        pid, mib = (x.strip() for x in line.split(","))
        if mib.isdigit():
            used[int(pid)] = used.get(int(pid), 0) + int(mib)
    return used


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("out", type=pathlib.Path)
    parser.add_argument("--with", dest="also", type=int, action="append", default=[])
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    command = args.command[1:] if args.command[:1] == ["--"] else args.command
    before = sum(gpu_mib().values())
    started = time.monotonic()
    process = subprocess.Popen(command)
    peak_gpu = peak_rss = 0
    while process.poll() is None:
        pids = tree([process.pid, *args.also])
        used = gpu_mib()
        peak_gpu = max(peak_gpu, sum(mib for pid, mib in used.items() if pid in pids))
        peak_rss = max(peak_rss, sum(resident_mib(pid) for pid in pids))
        time.sleep(0.5)
    record = {
        "command": command[-6:], "exit": process.returncode, "seconds": round(time.monotonic() - started),
        "peakGpuMib": peak_gpu, "peakRssMib": peak_rss, "otherGpuMibBefore": before,
    }
    records = json.loads(args.out.read_text()) if args.out.exists() else []
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(records + [record], indent=2) + "\n")
    return process.returncode


if __name__ == "__main__":
    sys.exit(main())
