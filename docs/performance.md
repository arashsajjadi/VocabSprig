# Performance

Every figure here comes from **Android emulators on a desktop host** (x86_64, 6 virtual CPUs, 8 GB RAM unless
stated), not from a phone. Treat them as relative figures and upper bounds for obvious problems, not as phone
performance. No physical Android device has been measured yet. Protocols: [benchmarks.md](benchmarks.md).

## 0.1.0-alpha.2 against alpha.1

Release builds with the debug signing key on the same API 36 emulator (16 KB pages, 6 virtual CPUs, 6 GB),
cold start to the first frame, median (max).

| | alpha.1 | alpha.2 |
|---|---:|---:|
| Right after installing, before Android compiles the app (10 starts) | 215 ms (234) | 315 ms (340) |
| Compiled from the baseline profile (15 starts) | 216 ms (237) | 217 ms (234) |
| Universal APK, signed | 149.7 MB | 150.2 MB |

The slower first starts disappear once Android compiles the app, which it does on its own when idle. The
baseline profile has not been regenerated for the new screens.

## Cold start and scrolling

Release code (R8) with the debug signing key, API 35 emulator, `android/benchmark`.

| Cold start, 10 iterations, median (max) | With baseline profile | Without |
|---|---|---|
| First frame | 247 ms (615 ms) | 261 ms (290 ms) |
| Today's content shown | 613 ms (1,350 ms) | 656 ms (707 ms) |

| Browsing the library, 5 iterations | P50 | P90 | P95 | P99 |
|---|---|---|---|---|
| CPU time per frame | 8.1 ms | 11.0 ms | 15.9 ms | 40.9 ms |
| Time past the frame deadline (negative is early) | -8.3 ms | -4.2 ms | 8.8 ms | 42.2 ms |

About one frame in twenty missed its deadline on this emulator. On API 36 the benchmark could not run: the
captured system trace was empty ("no such table: slice").

## Everyday operations

`PerformanceOnDeviceTest`, debug build (slower than a release), API 36 emulator with 16 KB pages.

| Operation | Median | P95 | Budget (p95) |
|---|---|---|---|
| Search as you type (1,207 queries) | 1.5 ms | 3.8 ms | < 150 ms |
| Grade an answer and record it (224 answers) | 1.1 ms | 1.6 ms | < 100 ms |

| Operation | Time |
|---|---|
| Replay a history of 30,322 events (what a merge does) | 2.0 s |
| Append 30,000 answers one batch (a test-only bulk path; source imports are far smaller) | 20.6 s |

Memory (PSS) with the catalogue open: 241 MB, debug build.

## Sentence checker on Android

`TutorOnDeviceTest`, API 36 emulator with 16 KB pages, 6 virtual CPUs and 16 GB of memory. It has no usable
graphics processor: creating the engine on one failed, and the app's device test chose the main processor
(3 threads). E2B and E4B passed the device test and answered in sentence practice.

| | E2B | E4B |
|---|---:|---:|
| Model file | 2.5 GB | 3.5 GB |
| Verify an installed file | 4.9 s | 6.9 s |
| Load, first time (again, with the runtime's cache) | 1.8 s (0.2 s) | 2.1 s (0.3 s) |
| Median check in the device test | 6.8 s | 16 to 18 s |
| First words in the device test | 3.4 s | 10.3 s |
| Correct sentence in practice | 7 s | 16 to 17 s |
| Sentence that gets a correction or no verdict | 7 to 16 s | 35 to 45 s |
| Memory with the model loaded (PSS) | 1.6 GB | 3.1 GB |
| Memory after release (PSS) | 286 MB | 320 MB |

These timings come from 0.1.0-alpha.1. A run of the same test with E2B for alpha.2 (6 GB of memory) checked
sentences in 6.7 to 7.5 s, used 1.6 GB with the model loaded and 314 MB after releasing it.

A sentence without the practised word is answered at once, without the model. E4B asks the model a second time
before showing a correction, which makes those checks slower. Speculative decoding made E2B 5% faster, less than
the 10% the app asks for; on E4B it gained 13% in one run and 7% in another, so the two runs chose differently.
Adaptive decoding did not finish in E4B's time budget. Stopping a reply part-way worked, and closing a loaded
model took under 0.1 s.

Gemma 4 12B, before the app limited it to the graphics processor, loaded on the main processor in 13 s, took
67 s per check (47 s to the first words) and 6.7 GB of memory; one run was closed by Android for lack of memory.

## Sentence checker on a desktop GPU

Not a phone: an RTX 5080 through LiteRT-LM's WebGPU backend, the same 81 sentences with each setting of
speculative decoding (a drafter inside the Gemma 4 files proposes words ahead of the model).

| Model | Speculative decoding | Median check | P95 | Peak GPU memory | Verdicts the same as off |
|---|---|---:|---:|---:|---:|
| Gemma 4 12B | off | 3.8 s | 5.7 s | 7.0 GiB | |
| | on | 2.5 s | 4.2 s | 7.2 GiB | 81 of 81 |
| | adaptive | 2.6 s | 4.3 s | 7.2 GiB | 81 of 81 |
| Gemma 4 E4B | off | 1.9 s | 2.9 s | 2.8 GiB | |
| | on | 1.2 s | 2.1 s | 2.8 GiB | 81 of 81 |
| | adaptive | 1.3 s | 2.1 s | 2.8 GiB | 81 of 81 |

The first words arrived after about 1.6 s (12B) and 0.7 s (E4B) with every setting. On a phone the app tries on
and adaptive on the fastest processor, and keeps speculative decoding only if plain decoding is at least 10%
slower and it still answers the test sentences correctly. It tries the 12B on the graphics processor only.

## Speech on Android

`SpeechOnDeviceTest`, same emulator. Installing the packs took 3 to 13 s each, and the self-check heard its
test sentence correctly. Playback of a recording worked; the emulator microphone records silence, which the
app flagged.

| Engine | Load | Time for about 5.7 s of audio | Memory (PSS) |
|---|---|---|---|
| Kristin voice | 1.1 s | 1.0 s to make it | 495 MB |
| Kokoro voice | 0.8 s | 3.8 to 4.5 s to make it | 599 MB |
| Moonshine tiny recogniser | 0.2 s | under 0.1 s to transcribe it | 399 MB |

The recogniser misheard parts of the synthetic speech, which is why its transcript can be edited before
checking.

## Size

The universal release APK is 150 MB: native libraries for three processor types (x86_64 59 MB,
arm64-v8a 50 MB, armeabi-v7a 18 MB), the content catalogue (17 MB compressed, 94 MB unpacked) and about 4 MB of
code and resources. The app bundle is 80 MB; Play delivers one processor type from it, about 72 MB for arm64.
Sentence-checker models and speech packs are separate, optional downloads.

## Not measured

- Any physical phone, battery drain, heat and sustained speed.
- The sentence checker on a phone's processor or graphics processor.
- Speech recording and recognition on real hardware and with real voices.
- A 30-minute mixed study session, repeated model loading, and leak checks.
