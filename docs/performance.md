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

## Size

The universal release APK (unsigned) is 136 MB, most of it native libraries for three processor types
(x86_64 59 MB, arm64-v8a 50 MB, armeabi-v7a 18 MB); the bundled catalogue is 4 MB. An app bundle delivers one
processor type only. Sentence-checker models and speech packs are separate, optional downloads.

## Not measured

- Any physical phone, battery drain, heat and sustained speed.
- Model loading and inference speed on a phone (desktop figures are in
  [tools/tutor-eval](../tools/tutor-eval/README.md)).
- Speech recording and recognition on real hardware.
- A 30-minute mixed study session and leak checks.
