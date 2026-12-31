# Several devices, backups and erasing

VocabSprig has no server and no account. Devices exchange progress directly, over Bluetooth or as files
the learner moves, and every file and connection is encrypted.

## Two kinds of file

| File | Purpose | What opening it does |
|---|---|---|
| `.lexsync` | learning progress | adds what is missing; never replaces anything |
| `.lexbackup` | a snapshot | replaces this device's learner data, after a preview and confirmation |

Both start with one plain line naming the format, its version and the id of the recovery key, followed by
the encrypted part: a ZIP with a manifest written last. The manifest records the length and SHA-256 of
each section, who made the file, the ranges of records it holds and the word packs the history refers to.
Readers accept only the known section names, never write to a path taken from a file, and stop at fixed
size and record limits. The file name is only a label.

## Recovery key

A random 128-bit key, shown in groups of four Crockford base32 characters with check characters that catch
typing mistakes. It is the only thing that opens a file, so it must be kept apart from the files. A lost
key cannot be recovered. On a device the key is stored sealed by the Android keystore. A new key can be
made when a device is removed; old keys are kept so earlier files still open.

Encryption is Tink streaming AEAD (AES-128-GCM with HKDF-SHA-256 in 4 KiB segments). Each file gets its
own derived key, the header line is authenticated with it, and changed or truncated data is refused.

## Identity and merging

Each learner and each installation has a random id. Every record has its own id and a sequence number
counted per installation. A restored or copied database keeps its records and writes new ones under a new
installation id.

When records arrive:

- A record already present with the same content is ignored, so importing twice changes nothing.
- The same id or sequence number with different content is set aside for the learner and not applied.
- A device tracks which sequence numbers it holds, so a missing earlier record is still asked for even
  when later ones have arrived.
- Deletions travel as records of their own and remove the private words, so an old file cannot bring
  deleted data back.
- Times that cannot be right are kept but do not move the schedule. All devices use one study time zone.
- Different goals set on two devices are both shown until the learner picks one.
- Words this device cannot show keep their history until the matching word pack is installed.
- Histories that were started separately are combined only after the learner confirms.

All screens are rebuilt from the records, so devices that hold the same records show the same results.

## Nearby exchange

The two devices are first paired in Android's Bluetooth settings. One waits and the other chooses it; the
app never scans and asks only for the nearby devices permission. The secure Bluetooth connection carries
TLS with a key held in each device's keystore. The first time, both people compare two 20-digit numbers
and confirm on both screens. A device reports success only after the other side has saved what it sent.

A file shared with another app is one-way. The app says so, and offers to send updates back after an
import.

## Backup, restore and erase

A backup holds the learner database and the preferences that make sense on another device. Tutor
conversations are included only when chosen. Keys, paired devices and device settings are never included.

A restore is decrypted and checked in a separate copy first. It keeps a safety copy for a week and keeps
things deleted since the backup deleted unless the learner chooses otherwise. Reminders stay off, with a
note if the backup had them on. **Erase all data** clears everything the app stores on the device,
including installed packs. Files already shared and other devices keep their copies.

## Checks

JVM tests cover the file format (wrong key, changed and cut-off files), merging and convergence, backup
and restore, deletion, the nearby protocol over real TLS and the screens. `KeystoreOnDeviceTest` checks the
keystore-held keys and needs a device or emulator.

Checked by hand on two Android 15 emulators: pairing and exchange over emulated Bluetooth, sharing into
the app, saving and restoring a backup, erasing, and a minified release build. Not yet checked: two
physical devices of different brands, Quick Share and USB transfer.
