# Google Play checklist

Prepared material only. Nothing has been submitted or published, and publishing needs the owner's approval.
Rules were read from Google's pages on 2026-12-31; check them again before any submission.

| Requirement | Source | Status |
|---|---|---|
| New apps target Android 16 (API 36) or higher | [target SDK](https://developer.android.com/google/play/requirements/target-sdk) | Met: `targetSdk` 36 |
| 16 KB memory pages for native libraries (updates blocked from 2027-02-01) | [page sizes](https://developer.android.com/guide/practices/page-sizes) | See [test results](../test-results.md) |
| App Bundle: base module up to 500 MB compressed download | [size limits](https://support.google.com/googleplay/android-developer/answer/9859372) | Met: see [performance](../performance.md) |
| Apps that generate content with AI need in-app flagging that reaches the developer without leaving the app | [AI-generated content](https://support.google.com/googleplay/android-developer/answer/13985936) | **Blocked**: see below |
| Data safety form | [data safety](https://support.google.com/googleplay/android-developer/answer/10787469) | Prepared: [data-safety.md](data-safety.md) |
| Privacy policy at a public URL | Data safety form | Text prepared: [privacy-policy.html](privacy-policy.html); not hosted |
| New personal accounts: closed test with 12 testers for 14 days | [testing requirement](https://support.google.com/googleplay/android-developer/answer/14151465) | The owner's account type is not known |
| Signing: upload key and Play App Signing | [RELEASE.md](../RELEASE.md) | A release key signs GitHub builds; no upload key or Play enrolment yet |
| Content rating questionnaire | Play Console | Notes: [content-rating.md](content-rating.md) |
| Listing text and graphics | Play Console | [listing.md](listing.md); screenshots in [images](images/) |
| Review access | Play Console | No account or login: [testing.md](testing.md) |

## Open decision: AI flagging

The app has no internet permission and no server, so flagged checker feedback is recorded only on the phone.
That does not meet the reporting rule, so a public Play release with the sentence checker stays blocked. The options,
which only the owner can choose between:

1. Publish a build without the sentence checker (no generated content), keeping everything else.
2. Add a reporting channel, which means a network permission and a place that receives reports.
3. Keep the sentence checker out of Google Play and distribute it only outside the store.
