#!/usr/bin/env python3
"""Runs every candidate model over one split, several at a time when the GPU has room.

    python3 -I tools/tutor-eval/compete.py --models DIR --out DIR [--split screen] [--jobs 2]
        [--parallel 1] [--catalog tools/tutor-eval/candidates.json] [--only ID,...]

Each job is its own process judging one case at a time, which reproduces a one-at-a-time run exactly.
The largest models go first; a job starts when its estimated GPU memory fits beside the running ones,
and a job that fails runs once more alone.
Each model writes its own directory under --out, and a run resumes where it stopped. Put --out on a
real disk, because each job caches about a copy of its model there while it runs. Times measured here
are not latency results: the models share the GPU.
"""

import argparse
import json
import os
import pathlib
import shutil
import subprocess
import time

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parent.parent
HARNESS = HERE / "build/install/tutor-eval/bin/tutor-eval"
JAVA = "/usr/lib/jvm/java-25-openjdk-amd64"


def free_mib():
    out = subprocess.run(
        ["nvidia-smi", "--query-gpu=memory.free", "--format=csv,noheader,nounits"],
        capture_output=True, text=True, check=True,
    ).stdout
    return int(out.strip().split("\n")[0])


def estimate_mib(model, parallel):
    """GPU memory one job is expected to need: the weights, plus buffers and a cache per parallel case.

    Calibrated on a 2.4 GB model, which used 3.1 GB (concurrency.py)."""
    return int(model.stat().st_size / 2**20 * 1.2) + 350 + 350 * parallel


def start(args, model_id, model, alone):
    out = args.out / model_id
    out.mkdir(parents=True, exist_ok=True)
    command = [
        str(HARNESS), "--root", str(ROOT), "--model", str(model), "--catalog", str(args.catalog),
        "--out", str(out), "--split", args.split, "--backend", "gpu", "--parallel", str(args.parallel),
    ]
    if not alone:
        command.append("--shared-gpu")
    log = (out / "log.txt").open("a")
    log.write(f"$ {' '.join(command)}\n")
    log.flush()
    # A native crash writes its report beside this job's log, not into the folder the script was run from.
    crash = f"-XX:ErrorFile={out.resolve()}/hs_err_pid%p.log"
    env = dict(os.environ, JAVA_HOME=JAVA, JAVA_TOOL_OPTIONS=crash)
    process = subprocess.Popen(command, env=env, stdout=log, stderr=subprocess.STDOUT)
    return {"id": model_id, "model": model, "process": process, "log": log, "started": time.monotonic()}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--models", type=pathlib.Path, required=True)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--catalog", type=pathlib.Path, default=HERE / "candidates.json")
    parser.add_argument("--split", default="screen")
    parser.add_argument("--jobs", type=int, default=3)
    parser.add_argument("--parallel", type=int, default=1)
    parser.add_argument("--only", help="model IDs, comma-separated")
    parser.add_argument("--reserve-mib", type=int, default=1200, help="GPU memory to leave free")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)

    catalog = json.loads(args.catalog.read_text())["models"]
    wanted = args.only.split(",") if args.only else [m["id"] for m in catalog]
    queue = [(i, args.models / f"{i}.litertlm") for i in wanted]
    missing = [i for i, path in queue if not path.is_file()]
    if missing:
        raise SystemExit(f"No file for {', '.join(missing)}")
    queue.sort(key=lambda job: -job[1].stat().st_size)
    budget = free_mib() - args.reserve_mib  # Measured before any job loads, so estimates add up safely.

    running, retried, outcomes = [], set(), {}
    began = time.monotonic()
    while queue or running:
        for job in list(running):
            code = job["process"].poll()
            if code is None:
                continue
            running.remove(job)
            job["log"].close()
            # The GPU cache is as large as the model; drop it once the job is over.
            shutil.rmtree(args.out / job["id"] / "work" / "cache", ignore_errors=True)
            minutes = (time.monotonic() - job["started"]) / 60
            print(f"{job['id']}: exit {code} after {minutes:.1f} min", flush=True)
            if code != 0 and job["id"] not in retried:
                retried.add(job["id"])
                queue.append((job["id"], job["model"]))
            else:
                outcomes[job["id"]] = {"exit": code, "minutes": round(minutes, 1)}
        while queue and len(running) < args.jobs:
            if running and any(j["id"] in retried for j in running):
                break
            used = sum(estimate_mib(j["model"], args.parallel) for j in running)
            fits = next(
                (job for job in queue if not running or (
                    job[0] not in retried and used + estimate_mib(job[1], args.parallel) <= budget)),
                None,
            )
            if fits is None:
                break
            queue.remove(fits)
            model_id, model = fits
            alone = model_id in retried
            running.append(start(args, model_id, model, alone=alone or args.jobs == 1))
            print(f"{model_id}: started ({len(running)} running)", flush=True)
        time.sleep(5)
    outcomes["total_minutes"] = round((time.monotonic() - began) / 60, 1)
    (args.out / "competition.json").write_text(json.dumps(outcomes, indent=2))
    print(json.dumps(outcomes))


if __name__ == "__main__":
    main()
