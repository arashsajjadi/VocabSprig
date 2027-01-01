# Architecture

One Android app module (`android/app`, Kotlin, Jetpack Compose, minSdk 26, targetSdk 36) plus build and
evaluation tools. Everything runs on the device; there is no server.

## Build inputs

| Part | Role |
|---|---|
| `dataset-builder/` | Turns authored content and pinned evidence into the read-only content database, the voices' pronunciation list and a build report. Runs inside the Gradle build. |
| `android/app/schemas/` | Exported Room schemas of both databases. |
| `tools/` | Desktop evaluations of the sentence checker, speech recognition, voices and pronunciation scoring. |
| `android/benchmark/` | Startup and frame benchmarks on a device, and the journeys for the baseline profile. |

Dependency versions are locked and their checksums verified (`gradle/verification-metadata.xml`).

## Packages

| Package | Responsibility |
|---|---|
| `data/content` | The content database, installed from the app's assets and replaced when its version changes. |
| `data/learner` | The learner database: an append-only event log and the tables rebuilt from it. |
| `data/sources` | Word lists and `.lexpack` packages: parsing, validation, preview and installation. |
| `learning` | Pure rules: projecting events into learner state, FSRS-6, placement, planning. |
| `exercises` | The 29 exercise types and grading. |
| `session` | Runs a lesson and records what happened. |
| `reports`, `reminders` | Progress, milestones and notification timing. |
| `speech` | System voice, optional sherpa-onnx voices and recognisers, recording. |
| `download` | Resumable, verified downloads of models and speech files as WorkManager work. |
| `tutor` | Optional sentence checker on a Gemma model through LiteRT-LM: prompts, context, guards, tuning. |
| `sync` | Encrypted files, Bluetooth exchange, merge rules, backup, restore and erase. |
| `ui` | Screens; they read state and call the services above. |

What the starting-point check and the weekly check measure, and what their results may be used for, is in
[assessment.md](assessment.md).

`AppGraph` builds the object graph; heavy objects are created on first use. Debug builds add a Diagnostics
screen (`app/src/debug`) showing why each lesson item was chosen, the evidence behind each schedule change,
goal feasibility and what each engine reports.

## Learning state

What the learner did is stored as events with random ids and a sequence number per installation. All learner
state (memory, goals, milestones, study time) is a projection of those events (`learning/Projector`), so
merging another device's events and rebuilding gives the same result everywhere. Content, database schema,
exercise, scoring, scheduling, prompt and protocol versions are recorded separately from the app version.

## Heavy models

The checker, recogniser and voice models share one `ResourceCoordinator`: one heavy model is in memory at a
time, nothing is loaded at start-up, and it is released when idle, in the background or when memory is low.
The app asks Android which features the device has and offers each optional pack only as far as it can run;
lessons never depend on them.

A checker model downloads inside the app from its publisher, as background work that resumes after an
interruption; only a file matching a pinned SHA-256 is moved into place. Three tiers (Light, Balanced, High
accuracy) are offered by what the phone can run, and one is recommended. A test
on the phone picks the processor and whether speculative decoding helps, and a model already in use stays until
its replacement passes that test. A model that fails to load is not tried again until it is tested, and the
runtime's cache for a model is deleted with it, and after the app closes while loading it.
