# Data safety worksheet

Answers for the Play Console form, with the reason for each. Check them against the current form.

| Question | Answer | Why |
|---|---|---|
| Does the app collect or share any of the required user data types? | No | It has no internet permission. Data is processed on the device. |
| Progress exchanged between the user's devices | Not collected | The user starts it, and it is end-to-end encrypted with a key only their devices hold; neither the developer nor anyone else can read it. |
| Backup files | Not collected | The user saves them where they choose; the developer never receives them. |
| Microphone audio | Not collected | Kept in memory while practising, then discarded. |
| Usage access (screen on/off times) | Not collected | Optional; only an hours-of-day estimate is kept on the device. |
| Data encrypted in transit | Yes | Bluetooth exchange uses TLS; files are encrypted. |
| Users can request deletion | Yes | **Erase all data** in the app, or uninstalling, removes everything on the device. |
| Account creation | None | There are no accounts. |
