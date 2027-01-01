# Test results

Checks of 2027-01-01 on a Linux desktop with JDK 17 and Android emulators. **No physical Android device was
used.**

## Automated tests (commit `8e3c992`)

| Suite | Tests | Failed | Skipped |
|---|---:|---:|---:|
| Unit and Robolectric tests, including ten screen layouts (`:app:testDebugUnitTest`) | 505 | 0 | 1 |
| Content builder (`dataset-builder/tests`) | 52 | 0 | 0 |
| Tutor evaluation harness (`tools/tutor-eval`) | 13 | 0 | 0 |

The skipped test only writes the full planner comparison when asked. Android lint: 0 errors, 16 warnings
(newer tool versions, free-space API suggestions, target SDK and style).

`FoldingPostureTest` had failed intermittently: it tapped "Continue" while the setup screen was still
checking the phone and changing height. The tests now wait for that check, and the two setup walk-throughs
passed 15 times in a row.

Continuous integration runs these suites, lint, the debug and release builds and a smoke flow on an emulator
for each push; it passed on `ab23412`.

## Device tests on emulators

Builds of commits `5bd03a4` to `5a2fa4c`; later commits changed tests, documents, the catalogue's accuracy
figures and two settings texts. API 36 with 16 KB memory pages unless stated.

| Test | Result |
|---|---|
| `SmokeTest` on a fresh install: setup, a lesson, search, progress (API 36 and API 35) | Passed |
| `KeystoreOnDeviceTest`, `ReportDialogTest`, `CreateCollectionTest`, `PerformanceOnDeviceTest` | Passed |
| `SpeechOnDeviceTest` with the Kristin and Kokoro voices and the Moonshine and Whisper recognisers: record and play back, install, speak, recognise, every pronunciation token | Passed, also in airplane mode |
| `SystemVoiceOnDeviceTest` | Passed on API 35. The API 36 16 KB image's voice engine writes no audio; the app detects this and shows text instead |
| `TutorOnDeviceTest` with Gemma 4 E2B and E4B (16 GB of memory) | Passed; [timings](performance.md#sentence-checker-on-android) |
| `TutorOnDeviceTest` with Gemma 4 E2B in airplane mode (8 GB), then `SmokeTest` | Passed |
| `TutorOnDeviceTest` with Gemma 4 12B, before it was limited to graphics processors | Passed on the main processor on the second run; Android closed the first for lack of memory |
| `NearbyOverBluetoothTest` | Not run: needs two devices |

The system log of a checker session holds no learner sentence or instruction text outside the test's own
lines.

## Release build (commit `8072b28`)

`./gradlew :app:assembleRelease :app:bundleRelease`; the artifacts are unsigned.

| Check | Result |
|---|---|
| Universal APK | 149.7 MB |
| App bundle | 80.5 MB |
| Permissions | notifications, microphone, usage access, Bluetooth (connect; the old permission up to Android 11), wake lock, start after boot |
| Internet permission | none |
| Android backup | off (`allowBackup=false`) |
| 16 KB memory pages | every 64-bit native library aligned; `zipalign -P 16` passes |
| Signed with a throwaway key, airplane mode: setup, a lesson, search, a word page, progress, Learn, the empty sentence practice and the checker model catalogue | Passed, no crash |
| Reminder scheduled again after a reboot, without opening the app (commit `5a2fa4c`) | Passed |

## Not run

Physical phones and tablets, graphics and neural processors, Bluetooth between two devices, TalkBack used by a
person, a production-signed build and Play review.
