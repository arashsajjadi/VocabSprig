# Sentence checker evaluation

Runs the app's own sentence-checking code (routing, instructions, context builder, record validator,
verdict rules and feedback wording) against a real model on a desktop computer. It compiles those files
straight from `android/`, so it measures what ships. **Desktop results are not phone results**: speed,
memory and heat must be measured on Android hardware.

## What is checked

The checker tells the learner that a sentence is correct, correct but using the word as another word class
or with another meaning, in need of a change (with a corrected sentence), or that it is not sure; or,
without the model, that the word is missing. Every case says what the learner should be told, and the
verdict and correction are graded:

| Grade | Meaning |
|---|---|
| pass | the right verdict, with a correction that matches a reference when one is needed |
| fail | a wrong verdict: a missed error, a false correction or a false claim of another class or meaning |
| other correction | an error was found but corrected differently from every reference; needs review |
| abstained | the checker said it was not sure, where the case has a clear answer |
| invalid | no valid record after one retry |

The report separates harmful feedback (false corrections, false claims and missed errors) from
abstention, so refusing to judge never raises a score. The wording of explanations is not graded; read
`results.jsonl` for that.

The cases are described in [cases/README.md](cases/README.md). No person has validated them.

## Running

Needs JDK 17 to build and a Java 25 runtime to run, because the desktop LiteRT-LM library is built for
Java 25. The model file is checked against its catalogue entry before it is loaded.

```bash
./android/gradlew -p tools/tutor-eval test installDist
JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 tools/tutor-eval/build/install/tutor-eval/bin/tutor-eval \
  --model /path/to/gemma-4-E4B-it.litertlm --out /tmp/eval-run
```

The run resumes where it stopped if interrupted. It writes `results.jsonl`, `run.json` and `report.md` to
`--out`; `--report-only` rebuilds the report. `--help` lists the options. `facts.py` copies the catalogue
facts of the usage words into `cases/facts.json`; rerun it after a debug build when those words change.

## Comparing models

`compete.py` runs every model in a folder over one split, several at once when the GPU has room, and
`summarize.py` tabulates the reports.

```bash
python3 -I tools/tutor-eval/compete.py --models ~/.cache/vocabsprig/models/candidates --out DIR --split test
python3 -I tools/tutor-eval/summarize.py DIR
```

`concurrency.py` measured how to share this machine's GPU (RTX 5080, 16 GB, about 3.5 GB used by the
desktop; LiteRT-LM 0.21.0 on WebGPU; Qwen3.5 4B int4, on 40 cases of an earlier version of the harness, so
read the rates as rough):

| Setup | Cases/min | Added GPU memory | Outputs against one at a time |
|---|---|---|---|
| 1 process, 1 case at a time | 61 | 3.1 GB | a repeat run is identical |
| 1 process, 2 at once on one engine | 94 | 3.3 GB | 5 of 44 differ |
| 1 process, 4 at once on one engine | 99 | 3.4 GB | 3 of 44 differ |
| 2 processes | 93 | 6.2 GB | identical |
| 3 processes | 98 | 9.4 GB | identical |
| 4 processes | 108 | 12.4 GB | identical |
| 2 processes, 2 at once each | 113 | 6.5 GB | 7 of 44 differ, one a judged explanation |

Sharing an engine changes some outputs even at temperature 0, so comparisons use separate processes, at
most three so large models and the desktop keep their memory, and latency is measured separately with
nothing else on the GPU. Each process writes a GPU weight cache about as large as the model, so keep
`--out` on a real disk.
