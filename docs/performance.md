# Performance

Every figure here comes from **Android emulators on a desktop host** (x86_64, 6 virtual CPUs, 8 GB RAM),
not from a phone. Treat them as relative figures and upper bounds for obvious problems, not as phone
performance. No physical Android device has been measured yet. Protocols: [benchmarks.md](benchmarks.md).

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
| Search as you type (304 queries) | 1.5 ms | 6.1 ms | < 150 ms |
| Grade an answer and record it (233 answers) | 1.4 ms | 6.2 ms | < 100 ms |

| Operation | Time |
|---|---|
| Replay a history of 30,297 events (what a merge does) | 1.5 s |
| Append 30,000 answers one batch (a test-only bulk path; source imports are far smaller) | 20.6 s |

Memory (PSS) with the catalogue open: 241 MB, debug build.

## Sentence checker on Android

`TutorOnDeviceTest`, API 36 emulator with 16 KB pages, Gemma 4 E2B. The emulator has no usable graphics
processor: engine creation there failed, and the app's device test chose the main processor (3 threads).

| Step | Time |
|---|---|
| Import the 2.5 GB model file and verify it | 41 s |
| Load the model (cold start) | 3.7 s |
| Check a sentence, median during device testing | 7.2 s |
| Four checks in sentence practice | 7.3 to 16.5 s |
| Answer a follow-up question (first words) | 2.9 s (1.8 s) |

Stopping a reply part-way worked. Memory was 1,574 MB PSS with the model loaded and 434 MB after it was
released.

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

The universal release APK (unsigned) is 136 MB, most of it native libraries for three processor types
(x86_64 59 MB, arm64-v8a 50 MB, armeabi-v7a 18 MB); the bundled catalogue is 4 MB. An app bundle delivers one
processor type only. Sentence-checker models and speech packs are separate, optional downloads.

## Not measured

- Any physical phone, battery drain, heat and sustained speed.
- The sentence checker on a phone's processor or graphics processor, and the larger E4B model on Android.
- Speech recording and recognition on real hardware and with real voices.
- A 30-minute mixed study session, repeated model loading, and leak checks.
