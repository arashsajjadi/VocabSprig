# Privacy

VocabSprig runs on your device. It has no account, server, ads, analytics or subscriptions, and it does not
declare the `INTERNET` permission, so it cannot send anything over the network.

## What is stored, and where

Everything is kept in the app's private storage on your device:

- your goals and settings;
- your learning history: what you practised, your answers and their results, and reviews due;
- words and lists you add, and word packs or models you install;
- sentences you had checked and the answers about them, which you can delete;
- reports you make about questions or checker answers (kept on the device; nothing is sent to anyone).

Android's cloud backup and device-to-device transfer are switched off for all of it. Uninstalling the app, or
**About → Delete data → Erase all data**, removes it. Version 0.1.0-alpha.1 could optionally keep an estimate
of the hours your screen is usually on; that feature and its permission are gone, and any stored estimate is
removed.

## Microphone

Recording starts only when you tap to speak. The sound stays in memory, is used to play back, compare and,
if you installed a recogniser, show a transcript, and is discarded when you delete it or move on. It is never
written to storage or shared.

## Permissions

| Permission | Why | When it is asked |
|---|---|---|
| Microphone | speaking practice | the first time you tap to speak |
| Notifications | study reminders | when you turn reminders on |
| Nearby devices (Bluetooth) | exchanging progress with your other devices | when you use Sync & backup |

Android also lists *run at startup* and *prevent sleep*, which the reminder scheduler uses.

## Sharing you choose

- **Your other devices:** progress travels over Bluetooth or in files you move yourself, encrypted with a key
  only your devices have. When two devices connect, they first exchange their names, random identifiers and
  record counts; learning records are sent only after that, and a new device only after you have compared and
  confirmed the numbers on both screens. See [SYNC.md](SYNC.md).
- **Backups:** a file you save yourself; checked sentences are included only if you choose.
- **Links:** About and the model download buttons open web pages in your browser only when you tap them.
- **Models and voices:** you download them from their publishers in your browser, under the publishers' own
  terms, and import the files. The app checks each file against a pinned checksum.

## Contact

Questions and problems: <https://github.com/arashsajjadi/VocabSprig/issues>. Do not attach personal data to a
public issue.
