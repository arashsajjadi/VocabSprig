# Privacy

VocabSprig runs on your device. It has no account, server, ads, analytics or subscriptions. It uses the internet
for one thing only: downloading the AI sentence checker and speech files you choose. Nothing you write, say or
learn is ever sent anywhere.

## What is stored, and where

Everything is kept in the app's private storage on your device:

- your goals and settings;
- your learning history: what you practised, your answers and their results, and reviews due;
- words and lists you add, and word packs, sentence checker models and speech files you download or add;
- sentences you wrote in sentence practice and the answers about them, which you can delete;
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
| Internet and network state | downloading files you choose, and asking before using mobile data | not asked; used only when you tap Download |
| Foreground service | keeping a download going, with a notification, when you leave the app | not asked |

Android also lists *run at startup* and *prevent sleep*, which the reminder and download scheduler uses.

## Downloads

Sentence checker models are downloaded from Hugging Face and speech files from GitHub, over HTTPS, from those
sites and their own file hosts only. The request names the file and the app ("VocabSprig"); like any web
request, it shows your network address to the publisher, whose terms apply. No account, identifier or learning
data is sent. Every file is checked against a pinned checksum before it is used, and you can remove it in the app.

## Sharing you choose

- **Your other devices:** progress travels over Bluetooth or in files you move yourself, encrypted with a key
  only your devices have. When two devices connect, they first exchange their names, random identifiers and
  record counts; learning records are sent only after that, and a new device only after you have compared and
  confirmed the numbers on both screens. See [SYNC.md](SYNC.md).
- **Backups:** a file you save yourself; sentences you wrote in practice are included only if you choose.
- **Links:** About opens web pages in your browser only when you tap them.

## Contact

Questions and problems: <https://github.com/arashsajjadi/VocabSprig/issues>. Do not attach personal data to a
public issue.
