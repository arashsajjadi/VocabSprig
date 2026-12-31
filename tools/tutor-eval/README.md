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

Published runs are kept under `results/`.
