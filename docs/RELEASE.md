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
  attaching a public binary release needs separate explicit approval from the owner.
