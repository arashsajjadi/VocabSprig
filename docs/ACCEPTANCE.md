# Acceptance ledger

Status values: `PASS`, `FAIL`, `BLOCKED`, `NOT RUN`. A row passes only when the named evidence exists and
ran; an implementation without a passing check stays `NOT RUN`. `FAIL` means a required part is known to be
missing or to fall short. `BLOCKED` means what is left needs a physical phone or signing credentials.

Evidence basis (details in [test results](test-results.md)):

- Unit and Robolectric tests under `android/app/src/test`, cited as `Class.test`.
- Content builder tests under `dataset-builder/tests`.
- Emulator runs. Devices: emulators and a desktop only; no physical Android device. GitHub releases are signed
  with the owner's key.

This ledger records the 0.1.0-alpha.2 brief. Checks for later releases are in [test results](test-results.md).

The language model only checks sentences, so chat-tutor features are not required (A10, U08, U09, U10, U13,
U15, E24). The interface and reports are English only.

## 0.1.0-alpha.2 brief

"Emulator" means an x86_64 API 36 emulator running the release build (R8) signed with a debug key. Nothing was
run on a physical phone.

| ID | Item | Status | Evidence | Not covered |
|---|---|---|---|---|
| 01 | Teach, practise, retrieve | Verified | `test_a_word_question_offers_four_words_with_one_defensible_answer`; `PlannerTest.aLessonMovesFromTheCardThroughSupportToRecallAlone`, `.wordsRecognisedOrClaimedAreRecalledLaterAndNotTaughtAsNew`; `RetentionRulesTest.baselineDecidesOriginAndOneReceptiveGuessProvesNothing`; `GraderTest.doNotKnowIsItsOwnResultNotAGuess`; `GoldenLessonTest` (hints, retries, skips, replay); lessons on the emulator | Register and near-synonym tasks; no person has judged the distractors. |
| 02 | First launch | Verified | `OnboardingFlowTest`, `FirstPlanScreenTest`, `SmokeTest`; on the emulator, a fresh install in airplane mode reached and finished the first lesson with no model, voice or permission | |
| 03 | Downloaded resources | Implemented, unverified on a phone | Emulator, real 2.5 GB Light file: download, airplane mode, restart, cancel, resume, low space, disk filling mid-download, removal, Try it now, feedback offline. Fixtures only: damaged or altered file (`HttpDownloadTest.aDifferentFileIsDeleted`, `ModelStoreTest.alteredOrUnknownFilesAreNeverKept`), failed check and keeping the working model, switching tiers (`ModelScreenTest.theLastCheckedChoiceStaysUntilAnotherPassesAndEachCanBeRemoved`), unsupported phones (`TiersTest`) | Balanced was not downloaded end to end here; High accuracy is not offered. |
| 04 | One plan | Verified | `GoldenLessonTest.thePlanShownBeforeStartingIsTheLessonThatRuns`, `.aFiveMinuteLessonTeachesOnlyWhatFits`; `ActivityTimerTest`; `FeasibilityTest` (infeasible goals, backlog, planned absence); `LearnScreenTest.aFinishedDayIsNotOfferedAsTodaysLessonAgain`; the earlier 22 against 34 minutes came from two different plans and is fixed | The daily figure is a simulated estimate until there is a week of the learner's own pace. One absence at a time. |
| 05 | Four destinations | Verified | `TodayScreenTest`, `LearnScreenTest`, `LibraryScreenTest`, `ProgressScreenTest`; emulator walkthrough | |
| 06 | Six settings rows | Verified | `SettingsScreenTest.sixRowsLeadSomewhereOrSwitchSomething`; emulator | |
| 07 | Readability and layout | Partial | Emulator: both themes, 200% text at 360 dp, 800×1280 dp tablet, rotation, typing with the keyboard. Simulated: `LayoutCoverageTest` (ten window sizes, split screen), `FoldingPostureTest`, `ContrastTest` | TalkBack by a person; any physical device, including the Galaxy models named in the brief. |
| 08 | Progress and motivation | Verified | `ProgressScreenTest`, `ReportEngineTest`, `MotivationTest`, `LearnerStoreTest.wordsTaughtBeforeAnyCheckEarnTheSameMilestonesAsAReplay`, `ReminderPolicyTest`, `ReminderEngineTest` | Phone makers' background limits on reminders. |
| 09 | Adaptation and content | Partial | `PlannerTest`, `RetentionRulesTest`, `SyncEngineTest`, `BackupServiceTest`; [planner evaluation](planner-evaluation.md) (simulation); [content audit](CONTENT.md#audit) over every item | Simulated learners only; no human content review; estimated against actual lesson time is unmeasured with learners. |
| 10 | Pronunciation practice | Verified without scoring | `PronunciationScreenTest`, `SpeechPacksTest`; emulator: permission, recording, silence, voice and recogniser downloads, offline | No pronunciation score ([why](../tools/pron-eval/README.md#decision)); a muted emulator cannot show recognition quality. |
| 11 | Identity and credits | Verified | `AboutScreenTest`, `DocumentTest`; [notices](../THIRD_PARTY_NOTICES.md); emulator screenshots in both themes | |

### Journeys

| ID | Journey | Result | Evidence |
|---|---|---|---|
| A | Fresh offline install completes a lesson | Passed | Emulator, airplane mode: 26 items, session completed |
| B | Unseen “mitigate” is taught or checked with four choices | Passed | The first card teaches it; `GoldenLessonTest.placementDropsWhenWordsAreUnknownAndTeachesNothing` and the four-word builder test |
| C | A guessed correct choice stays unverified | Passed | `RetentionRulesTest.baselineDecidesOriginAndOneReceptiveGuessProvesNothing`, `PlacementTest.oneLuckyAnswerDoesNotRaiseTheLevel` |
| D | Strong recognition, weak production leads to retrieval | Passed | `PlannerTest.recognisingAWordWellLeavesItsRecallDue`, `RetentionRulesTest.recognitionSuccessDoesNotMoveTheProductiveSchedule` |
| E | One action downloads, checks and activates; Try it now writes | Passed for Light | Emulator |
| F | An interrupted transfer resumes | Passed | Emulator: lost connection, closed app, cancel and resume; `HttpDownloadTest` |
| G | Low memory disables only that feature | Passed (emulated) | 2.5 GB emulator: every tier unsupported; `TutorServiceTest.withoutASupportedProcessorOrModelNothingIsLoaded`, `SentencePracticeTest.withoutAModelAnExampleIsOfferedInstead` |
| H | Signed update keeps history, settings, resources | Passed (emulated) | Published alpha.1, then the signed alpha.2 installed over it: same history and settings, model still in use, paused lesson resumed ([test results](test-results.md#upgrade-from-010-alpha1)) |
| I | Three overlapping sources, unique counts | Passed | `ListImportTest.threeOverlappingSourcesKeepEveryMembershipAndCountEachMeaningOnce` |
| J | Offline after downloads: lessons, feedback, speech | Passed | Emulator, airplane mode: lessons, a correction of the “impact” example, recording and transcript |
| K | Pause, rotation, background and process death restore the lesson | Passed | Emulator: same item and selection after the process was killed; 20 answers, 20 distinct tokens; `GoldenLessonTest.aNewProcessResumesTheSameItemAndRepeatedTapsDoNothing` |

## Acceptance rows

| ID | Area | Status | Evidence | Remaining gap |
|---|---|---|---|---|
| A01 | Build and identity | PASS | CI (clean checkout, locked dependencies, debug and release builds, debug install); `AboutScreenTest` (version, adaptive icon, public links, documents); `scripts/check_outgoing.py`; `THIRD_PARTY_NOTICES.md` covers every group in the release runtime classpath; CI passes on the release commit | None found. |
| A02 | Content | PASS | `test_build.py`: same digest on rebuild, only rights-cleared sources, nothing quarantined, duplicate meanings refused, separate study, practice and check sentences, wrong options never synonyms; counts per goal and rejected rows in the build report | No human review of definitions or sentences (disclosed). |
| A03 | Import | PASS | `ListImportTest` (504-row fixture with duplicates, ambiguous and unmatched rows; cancel, resume, corrupt, oversized and escaping inputs); `WordListTest.readsAHeaderedCsvWithABomQuotesAndUnicodeApostrophes` | None found. |
| A04 | Learner data | NOT RUN | `GoldenLessonTest.aNewProcessResumesTheSameItemAndRepeatedTapsDoNothing`; `BackupServiceTest` (WAL copy, restore on a new device, failed restore keeps data, wrong key and damaged files refused); `ContentInstallTest.aBrokenUpdateKeepsTheWorkingCatalogueAndAGoodOneReplacesIt`; `LexpackInstallTest.aNewRevisionReplacesContentButKeepsStudiedWords` | Schema upgrades cannot be exercised: only version 1 exists. The app update from alpha.1 keeps the data (journey H). |
| A05 | Assessment | PASS | `PlacementTest` (EAP against independent integration, extremes, skips, quota and seed, domains, prompt limits); `GoldenLessonTest.placementStopsAtItsTimeLimit` | The app uses the uncalibrated tier check; the tested EAP and information selection wait for calibrated items. |
| A06 | Planning | PASS | `PlannerTest` (uneven topics both ways, equal knowledge, recognition without recall, new exam, thin supply, fewer wasted introductions than fixed or frequency order); `FeasibilityTest` (impossible goal, missed week, 30-day deadline); [planner evaluation](planner-evaluation.md) (simulation) | Simulated learners only. |
| A07 | Scheduling | NOT RUN | `Fsrs6Test` (reference vectors); `EventCodecTest` (day rollover, DST, leap day); `RetentionRulesTest` (recognition does not move recall, replay order); `GoldenLessonTest.retriesAndSkipsAreNotEvidence`, `.aCheckOffersNoHint` | No migration exists yet: one schema and scheduler version. |
| A08 | Retention | PASS | `RetentionRulesTest` (day-1 success not retained, days 1, 3 and 8 with a fresh week-later check, 167 h 59 m does not qualify, lapses); `ReportEngineTest.wordsKnownBeforeTeachingAreNotCountedAsNewGains`, `.aDeclineIsShownAsADecline` | None found. |
| A09 | Exercises | PASS | `GoldenLessonTest.everyExerciseTypeIsAnsweredThroughTheLessonEngine` (all 28, each resumed in a new engine); `GraderTest` (orders, repeated words, spelling variants); `MicrophoneTest`; `GoldenLessonTest.withoutAVoiceNoQuestionNeedsSound`; `test_build.py` (answers not given away) | Screens are judged under U11–U14; interruption is tested at the engine, not per screen. |
| A10 | Tutor | FAIL | [Tutor evaluation](../tools/tutor-eval/results/README.md) with a holdout (same production prompt, runtime and settings); `SentencePracticeTest`, `TutorServiceTest`, `GuardsTest` | First-try validity (99%) unmet by every model, usage accuracy (90%) by E4B and E2B; no phone run. |
| A11 | Speech | FAIL | `SpeechSignalTest`; `SpeechCheckTest`; `SpeechPacksTest`; `MicrophoneTest`; [pronunciation evaluation](../tools/pron-eval/README.md) | No offline pronunciation scoring (the app says so). Fan noise, interruptions, headphones, dialects and a wrong reference untested. |
| A12 | Auto-tuning | BLOCKED | `OptimiserTest`, `ResourceCoordinatorTest`, `ModelStoreTest`, `AndroidConditionsTest`, `TutorServiceTest` (unsupported phone, CPU beating GPU, failed load, rejected file, heat, low memory and battery, time budget, release, greeting only from a working model); `TutorOnDeviceTest` on an emulator with the E2B, E4B and 12B files ([performance](performance.md)) | Real accelerator evidence needs a phone. |
| A13 | UI | NOT RUN | `LayoutCoverageTest` (10 sizes with large text, dark, landscape and a split-screen window: spoken names, touch size, overlap, clipping); `FoldingPostureTest`; `ContrastTest`; screen tests in the table below; keyboard checks by hand on an emulator (on-screen keyboard in portrait and landscape, Tab and Enter) | TalkBack untested; not every empty and failed state. |
| A14 | Reports | PASS | `WorkedReportTest`; `ReportEngineTest` (no invented numbers, declines, overlaps, disputed questions, profile filters, duplicate memberships); `ProgressScreenTest` | None found. |
| A15 | Motivation | PASS | `MotivationTest` (rest days, one day across devices, milestones once, minimum effort, return after absence, switched off) | None found. |
| A16 | Reminders | PASS | `ReminderPolicyTest` (crossing midnight, quiet hours, daily cap, travel and DST, late runs, study done, other device); `ReminderEngineTest`; `SettingsScreenTest`; on an emulator, the release build's reminder was scheduled again after a reboot, without opening the app | Phone makers' background limits are untested. |
| A17 | Merge correctness | PASS | `SyncEngineTest` (30 + 20 words with 10 shared, weeks apart, equal times, clock changes, goals, unknown words, same review, deletions, three devices) | None found. |
| A18 | Transport | BLOCKED | `PeerSessionTest`, `TransferArchiveTest`, `DevicesAndRestoreFlowTest` (local sockets and files) | Needs two physical devices: a real Bluetooth transfer, revoked permission, cancel during transfer, cross-brand pairs. |
| A19 | Convergence | PASS | `SyncEngineTest` (every order and repeat, A→B→C→A, missing sequence number, answers during a merge); `BackupServiceTest.aRestoreOnANewDeviceBringsEverythingUnderANewOrigin`; `DevicesAndRestoreFlowTest.progressFromAnotherDeviceIsImportedAndListed` (device preferences stay) | None found. |
| A20 | Offline and privacy | PASS | `BluetoothLinkTest.theManifestAsksForNothingBeyondConnecting`; `DataControlsTest` (including no Android backup or transfer); `HttpDownloadTest.onlyHttpsPublisherAddressesAreAccepted`; airplane mode on an emulator: first lesson, sentence feedback and speech after downloading; backup off; no learner or instruction text in the log of a checker session ([test results](test-results.md)) | The Bluetooth transfer itself is A18. |
| A21 | Performance | BLOCKED | [Performance](performance.md) (emulators) | No physical phone; 30-minute session, repeated model loading, leak and thermal runs. |
| A22 | Publication | PASS | Public repository, branch `main`; CI passes on the release commit from a clean checkout; build commands in the README; release artifacts, permissions and 16 KB check in [test results](test-results.md); [store checklist](store/checklist.md); signed APKs in the GitHub pre-releases; no Play upload | Play signing and submission need the owner. |

## Screens

A static element counts when a UI test renders its screen; other elements need a test that reaches them.
Empty, denied and failed states are judged under A13.

| ID | Screen | Status | Evidence | Gap |
|---|---|---|---|---|
| U01 | Welcome | PASS | `OnboardingFlowTest`; `DevicesAndRestoreFlowTest.aBackupIsRestoredFromTheWelcomeScreen`; `LayoutCoverageTest` | None found. |
| U02 | Goal | PASS | `OnboardingFlowTest.aSearchedGoalWithAVarietyAndNameLeadsToTheFirstLesson` | None found. |
| U03 | Plan | PASS | `PlanScreenTest`; `OnboardingFlowTest` | The button reads "Save plan". |
| U04 | Reminders | PASS | `SettingsScreenTest` (one switch and a time); `ReminderPolicyTest` | The separate routine screen was removed. |
| U05 | Placement | PASS | `LevelCheckScreenTest`; `PlacementTest`; `GoldenLessonTest` (placement) | Optional, offered with the first lesson and on Learn. |
| U06 | Sentence feedback | PASS | `ModelScreenTest` (three tiers, one recommendation, download, check, try, remove); `TiersTest` | Replaces device setup; accelerator evidence is A12. |
| U07 | First lesson | PASS | `FirstPlanScreenTest` (task and size, start, change topic, a topic with nothing new); `SmokeTest` | None found. |
| U08 | Today | PASS | `TodayScreenTest`; `OnboardingFlowTest` | None found. |
| U09 | Learn | PASS | `LearnScreenTest` (every entry, an open session first) | None found. |
| U10 | Sense study | PASS | `StudyCardTest` (reveal, save, practise or claim, playback, use in a sentence) | None found. |
| U11 | Exercise | PASS | `QuestionScreenTest` (choice, typing, hint, report, skip); `SessionTapTest`; `LayoutCoverageTest` | None found. |
| U12 | Passage | PASS | `QuestionScreenTest` (passage question; transcript hidden until answered) | None found. |
| U13 | Production | PASS | `ProductionViewTest` (writing, model answer, checker link); `SentencePracticeTest.writingFromALessonIsCheckedAtOnceAgainstItsTask` | None found. |
| U14 | Pronunciation | PASS | `PronunciationScreenTest` (listen, slow, record, compare, muted, silent, noisy, unavailable, sentence mode); `MicrophoneTest` | No pronunciation score (A11). |
| U15 | Sentence practice | PASS | `SentenceScreenTest` (verdict, flag, delete, stop); `SentencePracticeTest`; `LayoutCoverageTest` (landscape) | The follow-up chat was removed. |
| U16 | Session end | PASS | `LayoutCoverageTest` (lesson to summary); `LevelCheckScreenTest` | None found. |
| U17 | Library | PASS | `LibraryScreenTest` (status filters, search, playback, opening, collections, goals, more filters) | None found. |
| U18 | Sense details | PASS | `SenseScreenTest` (meaning, evidence, history and source; check sentences stay hidden) | None found. |
| U19 | Source workflow | PASS | `AddSourceFlowTest` (paste preview, install, package review, cancel); `CreateCollectionTest` (device) | None found. |
| U20 | Progress | PASS | `ProgressScreenTest` (review action, filters, profile filter, trend summary, details) | None found. |
| U21 | Motivation | PASS | `ProgressScreenTest.earnedMilestonesTheNextOneAndAChallengeAreShown`, `.habitsCanBeHidden` | None found. |
| U22 | Devices and sync | PASS | `DevicesScreenTest` (aliases, set-aside records, removal, forget, rename, recovery key); `NearbyScreenTest` (permission, Bluetooth off, paired devices, cancel); `DevicesAndRestoreFlowTest` | The number comparison is not exercised on screen; no real Bluetooth (A18). |
| U23 | Settings | PASS | `SettingsScreenTest` (every row opens its screen; appearance, sound, voice, history and reminder choices are kept); `DevicesAndRestoreFlowTest.erasingNeedsTheExtraTick` | Retention target is set on the plan screen. |
| U25 | About | PASS | `AboutScreenTest`; `DocumentTest` | None found. |

## Exercises

`PASS`: a test reaches the type in the lesson engine and answers it; audio is faked in tests.
`GoldenLessonTest.everyExerciseTypeIsAnsweredThroughTheLessonEngine` answers all 29 types and resumes each
in a new engine. Notes name what it does not cover.

| ID | Exercise | Status | Note |
|---|---|---|---|
| E01 | Word recognition | PASS | Nonwords screened by AI only. |
| E02 | Meaning in context | PASS | |
| E03 | Definition to word | PASS | |
| E04 | Word to meaning matching | PASS | |
| E05 | Word formation | PASS | |
| E06 | Blanks | PASS | |
| E07 | Order chunks | PASS | |
| E08 | Error correction | PASS | |
| E09 | Paraphrase | PASS | Written, not marked. |
| E10 | Collocation completion | PASS | |
| E11 | Dictation | PASS | |
| E12 | Listen and choose | PASS | |
| E13 | Listen and complete | PASS | |
| E14 | Listen and summarise | PASS | Spoken summaries not recorded in tests. |
| E15 | Reading comprehension | PASS | |
| E16 | Meaning from context | PASS | |
| E17 | Read aloud | PASS | Recording not exercised. |
| E18 | Repeat after model | PASS | Recording not exercised. |
| E19 | Shadow and compare | PASS | Recording not exercised. |
| E20 | Minimal pairs | PASS | Playback not exercised. |
| E21 | Original sentence | PASS | |
| E22 | Speak a sentence | PASS | Speech not exercised. |
| E23 | Situational response | PASS | |
| E24 | Task conversation | PASS | Partner lines are scripted. |
| E25 | Paragraph | PASS | |
| E26 | Short presentation | PASS | |
| E27 | Delayed recall | PASS | |
| E28 | Word choice (four words) | PASS | |

## Exam and goal variants

Every task type in each goal has practice items or passages (counted from the built catalogue; some have only
one), and `GoldenLessonTest.everyExamTaskCanBePractisedToTheEnd` plays each to the end. `PASS` also needs the
task's own media, checked by `TaskVisualsTest`; practice never counts toward progress or predicts a score.

| Variant | Status | Gap |
|---|---|---|
| CELPIP General | PASS | Original drawn pictures; one diagram reading drawn as a table. |
| IELTS Academic | PASS | Writing task 1 has drawn charts and a process diagram. |
| IELTS General Training | PASS | |
| TOEFL iBT | PASS | |
| Duolingo English Test | PASS | Original drawn pictures. |
| PTE Academic | PASS | Describe Image has drawn charts. |
| PTE Core | PASS | Describe Image has a drawn chart. |
| Cambridge B2 First | PASS | |
| Cambridge C1 Advanced | PASS | |
| Cambridge C2 Proficiency | PASS | |
| Oxford Test of English | PASS | |
| Oxford Test of English Advanced | PASS | |
| General, Everyday, Professional, Academic, Advanced | PASS | |
| Oxford online placement | NOT RUN | Not reproduced; the general level check is not an exam placement. |
| Custom | PASS | Name and task kinds chosen by the learner (`CustomGoalTest`). |
