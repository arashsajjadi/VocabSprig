# Release policy

## Numbering

- Software uses SemVer. The project starts at `0.1.0-alpha.1`.
- `versionCode` is a strictly increasing integer; every distributed Android build gets a new one.
- Content, database schema, exam profile, exercise, scoring, scheduling, prompt, protocol and model
  versions are independent of the app version and shown in About.
- `beta`, release candidate and `1.0.0` are reached only when the matching rows in `ACCEPTANCE.md` pass.

## Application identity

| Build | Application ID |
|---|---|
| Release | `com.arashsajjadi.vocabsprig` |
| Debug | `com.arashsajjadi.vocabsprig.debug` |

Name and ID check on 2026-12-31: a GitHub repository search and web searches found no app, repository or
store listing using "VocabSprig" or `com.arashsajjadi.vocabsprig`. A search is not legal clearance.

## Signing and publishing

- Release builds are signed only with key material the owner controls and supplies outside Git. Without it
  the build produces unsigned artifacts that are labelled as such. Debug keys are never used for release.
- Source is published to <https://github.com/arashsajjadi/VocabSprig>. Publishing to Google Play or
  attaching a public binary release needs separate explicit approval from the owner. The owner approved the
  GitHub pre-releases `v0.1.0-alpha.1`, `v0.1.0-alpha.2` and `v0.1.0-alpha.3` on 2027-01-01; Google Play is not
  approved.
- GitHub releases are signed with the owner's permanent app signing key (RSA 4096, alias `vocabsprig`),
  kept outside Git with an encrypted backup. It is never regenerated. Certificate SHA-256:
  `1785080d63fc91e0dc6fcb1d2f425c7098103440862960d7d1dd2966a8f0c0a6`.
- For Play App Signing, enrol with this key as the app signing key, so that Play and GitHub installs can
  update each other, and create a separate upload key.

## Artifacts

```sh
cd android
./gradlew :app:assembleRelease :app:bundleRelease
```

| File under `app/build/outputs/` | Use |
|---|---|
| `apk/release/app-release-unsigned.apk` | all processor types; sign before installing |
| `bundle/release/app-release.aab` | Google Play, which delivers one processor type per phone |

Record `sha256sum` of every file handed out.

## Installing a test build

A debug build installs directly: `adb install app/build/outputs/apk/debug/app-debug.apk`, or copy it to the
phone and allow the file manager to install unknown apps. To test the release build without the owner's key,
sign it with a throwaway key kept outside Git (`apksigner sign --ks test.jks app-release-unsigned.apk`) and
never pass it on as a release.

## Updates

- Android installs an update only if it is signed with the same key as the installed app. Changing keys means
  uninstalling, which deletes learning history, so learners need a backup first.
- With Play App Signing, Google signs what Play delivers. Choose at enrolment whether Play uses the same app
  signing key as builds shared directly; otherwise those installs cannot be updated by Play.
- Every release increases `versionCode`.

## Learner database

Before anyone else has a build, the schema may change freely. From the first shared build on, every schema
change needs a new Room version, a migration and a migration test against the exported schemas in
`app/schemas/`. Destructive migration is never allowed.

## Before sharing a build

- Unit, smoke and device tests pass; results recorded in [test-results.md](test-results.md).
- `android/app/src/main/assets` content, licences and [store checklist](store/checklist.md) reviewed.
- Version, changelog and checksums updated.
