# Anro Drive

A push-to-talk voice assistant for your own phone: speak a command to save a
note, set a reminder, or upload a file to your own Firebase project — and get
it back on any of your devices.

## What it does

- **🎤 Speak** button opens Android's normal speech-recognition screen (same
  one Google apps use). Nothing records until you tap it.
- Say **"remind me in 10 minutes to call Rafi"** → schedules a local
  notification at that time.
- Say anything else → saved as a text note in Firestore.
- **Pick file to upload** opens the system file picker. You choose the file;
  it uploads to Firebase Storage under your own user folder and shows up in
  the Files list with a download link.

## What it deliberately does *not* do

This app does not read or stream your screen, does not use an
AccessibilityService, does not request SMS/call/contacts access, and never
installs around Google Play Protect. Every permission (microphone,
notifications) is requested through the normal Android system dialog, and
every network action (speech, upload, saving a note) happens because you
tapped something — nothing runs silently in the background.

## One-time Firebase console setup

`google-services.json` (package `com.anro.drive`, project `zohir-ludo`) is
already in `app/`. In the Firebase console for that project:

1. **Authentication → Sign-in method → Anonymous → Enable.**
   The app signs in anonymously on first launch so Firestore/Storage rules
   have a stable `uid` per device. No email/password screen is shown to you.
2. **Firestore Database → Create database** (if not already created).
3. **Storage → Get started** (if not already created).
4. Deploy the included rule files so each device can only read/write its own
   data:
   ```
   firebase deploy --only firestore:rules,storage:rules
   ```
   (or paste `firestore.rules` / `storage.rules` into the console's Rules tab).

## Building

- **Android Studio**: open the folder, let it sync, Run.
- **GitHub Actions**: push to `main` (or run the workflow manually) and
  download `anro-drive-debug` from the run's Artifacts — builds
  `app-debug.apk` with plain `gradle`, no committed wrapper jar needed.

## Project layout

```
app/src/main/java/com/anro/drive/
  AnroApp.kt            Firebase init + notification channel
  MainActivity.kt        UI, speech recognizer, file picker, command parsing
  FirebaseRepo.kt         Firestore (notes) + Storage (files) calls
  ReminderScheduler.kt    AlarmManager scheduling
  ReminderReceiver.kt     Shows the reminder notification
firestore.rules, storage.rules   Per-user access rules
```

## Extending the command grammar

Commands are parsed in `MainActivity.handleCommand()` with a simple regex.
To add more commands (e.g. "delete the last note", "upload my last photo"),
add another `Regex(...).find(lower)` branch there.
