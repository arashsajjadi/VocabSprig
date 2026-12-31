# Tutor evaluation

Runs the app's own tutor code (routing, prompts, context builder, record validator and service)
against a real model on a desktop computer. It compiles those files straight from `android/`, so it
measures what ships. **Desktop results are not phone results**: speed, memory and heat must be
measured on Android hardware.

## Cases

`cases/` holds version 1 of the evaluation set: 1,700 cases in ten tasks.

| File | Cases | What is checked automatically |
|---|---|---|
| `errors.txt` | 300 | the error is corrected; the correction matches a reference exactly |
| `valid.txt` | 200 | no mandatory correction |
| `usage.txt` | 200 | the word's use is judged correct or incorrect |
| `questions.txt` | 200 | the right form or the key ideas appear |
| `contrasts.txt` + 1 thread | 150 | both words and the decisive ideas appear |
| `collocations.txt` | 150 | the natural pairing or the idiom's meaning appears |
| `practice.txt` + 19 threads | 150 | asks for a sentence with the word, no sample answer |
| `regional.txt` | 100 | no mandatory correction of a regional form |
| `paragraphs.txt` | 100 | the one faulty sentence is corrected, or nothing is |
| `ambiguous.txt` | 150 | any listed fix, no forced fix, more than one right answer, or a guardrail |

`threads.json` holds the multi-turn threads, including the mandatory imply/infer regression.

`cases/v2/` (855 reviewed cases for intermediate-to-advanced learners) and `cases/holdout/` (a sealed
set for the final choice) are described, with how their references were checked, in
[cases/README.md](cases/README.md).

* The cases were written for this project. No BEA GEC, ERRANT or BLiMP data is used. They have
  **not** been reviewed by a second person, so a reference may itself be wrong or too narrow.
* Key-idea and form checks are proxies. They do not judge the quality of an explanation; read the
  answers in `results.jsonl` for that. A correction outside the references is reported as
  "other correction" for human review, never as passed.
* `cases/dev/` is a small development split used for tuning instructions. Never tune on the
  evaluation cases.
* The smoke subset (the first five cases of each task and the regression thread) is frozen;
  `cases/smoke.sha256` detects changes.
* `cases/facts.json` copies the catalogue facts the app would send (project content, Apache-2.0).
  Regenerate it with `python3 facts.py` after a debug build.

## Running

Needs JDK 17 to build and a Java 25 runtime to run, because the desktop LiteRT-LM library is built
for Java 25. The model file is checked against the app's catalogue before it is loaded.

```bash
./android/gradlew -p tools/tutor-eval test installDist
JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 tools/tutor-eval/build/install/tutor-eval/bin/tutor-eval \
  --model /path/to/gemma-4-E2B-it.litertlm --out /tmp/eval-run
```

The run resumes where it stopped if interrupted. It writes `results.jsonl`, `run.json` and
`report.md` to `--out`; `--report-only` rebuilds the report. See `--help` output in `Main.kt` for
the options.

## Running in parallel

`concurrency.py` measures setups on this machine; `compete.py` runs many models with what it showed.
Measured on an RTX 5080 (16 GB, about 3.5 GB used by the desktop), LiteRT-LM 0.21.0 on WebGPU, with
Qwen3.5 4B int4 on 40 screening cases (44 results with thread turns); a short run of one model, so read
the rates as rough:

| Setup | Cases/min | Added GPU memory | Outputs against one at a time |
|---|---|---|---|
| 1 process, 1 case at a time | 61 | 3.1 GB | a repeat run is identical |
| 1 process, 2 at once on one engine | 94 | 3.3 GB | 5 of 44 differ |
| 1 process, 4 at once on one engine | 99 | 3.4 GB | 3 of 44 differ |
| 2 processes | 93 | 6.2 GB | identical |
| 3 processes | 98 | 9.4 GB | identical |
| 4 processes | 108 | 12.4 GB | identical |
| 2 processes, 2 at once each | 113 | 6.5 GB | 7 of 44 differ, one a judged explanation |

GPU use averaged 40–87%, memory-controller use 22–48%, at most 61 °C with no thermal slowdown. Sharing
an engine changes some outputs even at temperature 0, so comparisons use separate processes, at most
three so large models and the desktop keep their memory, and latency is measured separately with nothing
else on the GPU. LiteRT-LM has no batched text generation. Each process writes a GPU weight cache about
as large as the model, so keep `--out` on a real disk (a first 3-process run failed when a RAM-backed
`/tmp` filled up).

```bash
python3 -I tools/tutor-eval/compete.py --models ~/.cache/vocabsprig/models/candidates --out DIR
```

Published runs are kept under `results/`.
