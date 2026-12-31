#!/usr/bin/env python3
"""Measures how fast each way of running the evaluation completes cases on this computer's GPU.

A setup PxK starts P harness processes, each loading the model and taking every P-th case, and each
judging K cases at once on its one engine. Every setup runs the same cases, so the outputs are also
compared with the one-at-a-time baseline. Build the harness first (see README.md), then:

    python3 -I tools/tutor-eval/concurrency.py --model FILE --out DIR [--catalog FILE]
        [--setups 1x1,1x1,1x2,2x1,3x1] [--per-bucket 5] [--cpu-load N]

Put --out on a real disk: every process caches about one copy of the model there.
"""

import argparse
import json
import os
import pathlib
import shutil
import subprocess
import threading
import time

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parent.parent
HARNESS = HERE / "build/install/tutor-eval/bin/tutor-eval"
JAVA = "/usr/lib/jvm/java-25-openjdk-amd64"
FIELDS = [
    "memory.used", "utilization.gpu", "utilization.memory", "temperature.gpu", "power.draw",
    "clocks_event_reasons.sw_thermal_slowdown", "clocks_event_reasons.hw_thermal_slowdown",
]


def gpu_now():
    out = subprocess.run(
        ["nvidia-smi", f"--query-gpu={','.join(FIELDS)}", "--format=csv,noheader,nounits"],
        capture_output=True, text=True, check=True,
    ).stdout.strip().split("\n")[0]
    return [v.strip() for v in out.split(",")]


def rss_mib(pids):
    total = 0
    for pid in pids:
        try:
            for line in pathlib.Path(f"/proc/{pid}/status").read_text().splitlines():
                if line.startswith("VmRSS:"):
                    total += int(line.split()[1])
        except FileNotFoundError:
            pass
    return total // 1024


class Sampler(threading.Thread):
    def __init__(self, processes):
        super().__init__(daemon=True)
        self.processes = processes
        self.samples = []
        self.stop = threading.Event()

    def run(self):
        while not self.stop.is_set():
            live = [p.pid for p in self.processes if p.poll() is None]
            self.samples.append((time.monotonic(), gpu_now(), rss_mib(live)))
            self.stop.wait(0.25)


def run_setup(args, name, processes, parallel, directory):
    env = dict(os.environ, JAVA_HOME=JAVA)
    idle_vram = int(gpu_now()[0])
    load = [subprocess.Popen(["python3", "-I", "-c", "while True: pass"]) for _ in range(args.cpu_load)]
    running, logs, marks = [], [], []
    started = time.monotonic()
    for index in range(processes):
        out = directory / f"shard-{index}"
        out.mkdir(parents=True, exist_ok=True)
        command = [
            str(HARNESS), "--root", str(ROOT), "--model", str(args.model), "--out", str(out),
            "--split", "screen", "--limit", str(args.per_bucket), "--backend", "gpu",
            "--parallel", str(parallel), "--shard", f"{index}/{processes}",
        ]
        if args.catalog:
            command += ["--catalog", str(args.catalog)]
        log = (out / "log.txt").open("w")
        logs.append(log)
        running.append(subprocess.Popen(command, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True))
        marks.append({})

    def follow(process, log, mark):
        for line in process.stdout:
            log.write(line)
            log.flush()
            if " cases to run (" in line:
                mark["began"] = time.monotonic()
        mark["ended"] = time.monotonic()

    readers = [threading.Thread(target=follow, args=(p, logs[i], marks[i]), daemon=True) for i, p in enumerate(running)]
    for reader in readers:
        reader.start()
    sampler = Sampler(running)
    sampler.start()
    codes = [p.wait(timeout=args.timeout) for p in running]
    for reader in readers:
        reader.join()
    sampler.stop.set()
    sampler.join()
    for log in logs:
        log.close()
    for process in load:
        process.kill()
    # Each process writes a copy of the weights as a GPU cache; keep the disk for the next setup.
    for index in range(processes):
        shutil.rmtree(directory / f"shard-{index}" / "work" / "cache", ignore_errors=True)

    rows = {}
    for index in range(processes):
        results = directory / f"shard-{index}" / "results.jsonl"
        if results.is_file():
            for line in results.read_text().splitlines():
                row = json.loads(line)
                rows[(row["case"], row.get("step", 0))] = row
    began = min((m["began"] for m in marks if "began" in m), default=None)
    ended = max((m["ended"] for m in marks if "ended" in m), default=None)
    seconds = (ended - began) if began and ended else None
    during = [s for s in sampler.samples if began and s[0] >= began] or sampler.samples
    column = lambda i: [float(s[1][i]) for s in during if s[1][i].replace(".", "", 1).isdigit()]
    mean = lambda values: sum(values) / len(values) if values else 0
    return {
        "setup": name,
        "exit": codes,
        "cases": len({case for case, _ in rows}),
        "errors": sum(r["outcome"] == "error" for r in rows.values()),
        "evaluation_s": round(seconds, 1) if seconds else None,
        "total_s": round(time.monotonic() - started, 1),
        "cases_per_min": round(len({c for c, _ in rows}) / seconds * 60, 1) if seconds else None,
        "peak_vram_mib_added": max(int(s[1][0]) for s in sampler.samples) - idle_vram,
        "idle_vram_mib": idle_vram,
        "gpu_util_mean": round(mean(column(1))),
        "memory_util_mean": round(mean(column(2))),
        "temperature_max": max(column(3), default=0),
        "power_mean_w": round(mean(column(4))),
        "thermal_slowdown": any(s[1][5] == "Active" or s[1][6] == "Active" for s in sampler.samples),
        "peak_rss_mib": max((s[2] for s in sampler.samples), default=0),
        "cpu_load": args.cpu_load,
        "rows": rows,
    }


def differences(base, other):
    """Cases whose outputs differ from the baseline's."""
    keys = base.keys() & other.keys()
    changed = [k for k in keys if (base[k]["outcome"], base[k]["shown"], base[k].get("raw")) !=
               (other[k]["outcome"], other[k]["shown"], other[k].get("raw"))]
    graded = [k for k in changed if base[k]["outcome"] != other[k]["outcome"]]
    return len(keys), len(changed), len(graded), sorted(f"{c}:{s}" for c, s in changed)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--model", type=pathlib.Path, required=True)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--catalog", type=pathlib.Path)
    parser.add_argument("--setups", default="1x1,1x1,1x2,2x1,3x1")
    parser.add_argument("--per-bucket", type=int, default=5)
    parser.add_argument("--cpu-load", type=int, default=0, help="busy processes to run alongside")
    parser.add_argument("--timeout", type=int, default=3600)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)

    measured = []
    baseline = None
    for number, text in enumerate(args.setups.split(",")):
        processes, parallel = (int(v) for v in text.split("x"))
        name = f"{number:02d}-{text}" + (f"-cpu{args.cpu_load}" if args.cpu_load else "")
        result = run_setup(args, name, processes, parallel, args.out / name)
        rows = result.pop("rows")
        if baseline is None:
            baseline = rows
        else:
            common, changed, graded, which = differences(baseline, rows)
            result.update(compared=common, changed=changed, changed_outcome=graded, changed_cases=which[:20])
        measured.append(result)
        print(json.dumps(result), flush=True)
        (args.out / "measurements.json").write_text(json.dumps(measured, indent=2))


if __name__ == "__main__":
    main()
