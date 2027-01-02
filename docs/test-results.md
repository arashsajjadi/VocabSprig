# Test results

Checks for 0.1.0-alpha.3, run on 2027-01-01 on a Linux desktop with JDK 17 and Android emulators. **No
physical Android device was used.**

## Automated tests

| Suite | Tests | Failed | Skipped |
|---|---:|---:|---:|
| Unit and Robolectric tests, including ten screen layouts (`:app:testDebugUnitTest`) | 557 | 0 | 1 |
| Content builder (`dataset-builder/tests`) | 56 | 0 | 0 |
| Tutor evaluation harness (`tools/tutor-eval`) | 13 | 0 | 0 |

The skipped test only writes the full planner comparison when asked. Android lint: 0 errors, 15 warnings (newer
tool versions, free-space API suggestions, target SDK, an inlined API constant) and 1 hint.
`audit_content.py` found no defects in the 133,351 packaged exercises. Dependency versions are locked and their
checksums verified during every build.

Continuous integration runs these suites, lint, the debug and release builds and a smoke flow on an emulator
for each push.

## Instrumented tests

API 36 emulator with 16 KB memory pages, 6 virtual CPUs and 6 GB of memory.

| Test | Result |
|---|---|
| `SmokeTest` on a fresh install: setup, a lesson, search, progress | Passed |
| `ReportDialogTest`, `CreateCollectionTest`, `KeystoreOnDeviceTest`, `ReminderRebootSetupTest` | Passed |
| `PerformanceOnDeviceTest` | Passed |
| `TutorOnDeviceTest` with Gemma 4 E2B: install, device test, correct, off-task and faulty sentences, release | Passed |
| `SpeechOnDeviceTest`: microphone recording and playback | Passed; the two voice-pack cases were skipped (no pack files pushed) |
| `SystemVoiceOnDeviceTest` | Failed as expected on this image, as for alpha.2: its voice engine writes no audio, which the app detects and shows text instead |
| `NearbyOverBluetoothTest` | Skipped: needs two devices |

## Walkthroughs on an emulator

During development of this release, AI agents used the app as a new learner, twice: setup, first lessons and
the starting-point check. Also tried: a 4 GB phone, which can run no sentence checker, being offline, and 200%
text. The fixes from the second walkthrough were not walked through again by a new observer. This is not
research with learners.

## Release build

`./gradlew :app:assembleRelease :app:bundleRelease` from a clean copy of the sources; the artifacts are
unsigned until the owner's key signs them.

| Check | Result |
|---|---|
| Universal APK, signed | 150.6 MB (alpha.2: 150.2 MB) |
| App bundle | 81.4 MB |
| Signing certificate | the same as alpha.1 and alpha.2 |
| Permissions, minimum and target SDK, processor types | unchanged since alpha.2 |
| Android backup | off (`allowBackup=false`) |
| 16 KB memory pages | `zipalign -P 16` passes |
| Fresh install of the signed APK | setup and a whole first lesson, no crash |

## Upgrade from 0.1.0-alpha.2

On the API 36 emulator the published alpha.2 APK was installed and used: setup, part of a level check, a whole
lesson, a second lesson left paused, dark mode, reminders on, a saved word, a word of the learner's own, the
Light sentence checker and a natural voice downloaded in the app, and a checked sentence. The signed alpha.3
APK was then installed over it without uninstalling.

| Check | Result |
|---|---|
| Identity | same package and signing certificate, version code 2 to 3 |
| Learner database | every row present and unchanged after the first launch (58 events, 26 answers, three sessions); version 1, integrity check passes |
| Settings and reminder settings | byte for byte identical |
| Sentence checker and voice | same files, byte for byte; the checker is ready with no new download or test, and checked a sentence |
| Saved word, own word | both present |
| Paused lesson | resumed and completed |
| A level check left half done in alpha.2 (second run) | every row unchanged; resumed at the same question and finished. Its one earlier "I don't know" is counted as "wrong" in that result, because alpha.2 did not record the difference |

Going straight from 0.1.0-alpha.1 was checked too: history, settings and checker that alpha.1 had created, put
back on a fresh alpha.1 install, then alpha.3 installed over it. All 83 events, 56 answers and both sessions
were unchanged, settings and the model file identical, the checker ready without a new test, and the paused
lesson resumed at item 54 of 80.

## Upgrade from 0.1.0-alpha.1

Checked for 0.1.0-alpha.2.

On the API 36 emulator the published alpha.1 APK was installed and used: setup, a first lesson, new words from
a second lesson left paused, dark theme, reminders on, automatic audio off, and the Gemma 4 E2B file added and
device-tested. The alpha.2 APK signed with the release key was then installed over it without uninstalling.
This was run twice, the second time with the final release candidate over a fresh alpha.1 install carrying the
same history.

| Check | Result |
|---|---|
| Identity | same package and signing certificate, version code 1 to 2 |
| History | the same 83 events, 56 answers, two sessions and plan; database version 1, integrity check passes |
| Settings | byte for byte identical |
| Sentence feedback | the added model is still installed and in use, with no new download or test; a sentence was checked |
| Paused lesson | resumed at item 54 of 80, and the next answer was recorded |

## Not run

Physical phones and tablets, graphics and neural processors, the Balanced and High accuracy checkers, Bluetooth
between two devices, TalkBack used by a person, human review of the content, and Play review.
