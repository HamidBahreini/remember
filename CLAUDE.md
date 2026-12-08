# CLAUDE.md — Remember (language-learning app)

## What this project is
Remember is a single-user Android app for learning French and English. It is a spaced-repetition flashcard app (like AnkiDroid) with built-in AI:
- ask Claude or Gemini questions from inside the app,
- talk to a voice tutor that writes down mistakes and turns them into cards,
- generate pictures for cards with Gemini,
- make reliable backups.

English is the app's default language and the language of meanings and explanations; Persian is optional (SPEC §2).
Full requirements: `SPEC.md`. Public roadmap and status: `docs/PROGRESS.md`. Built-in lesson content: `docs/lessons/`.
Installed by sideloading; not published on Google Play.

## Private notes (never public)
The repository is public. The owner's personal files live in `private/`, which is git-ignored: the learner profile and goals, device details, the detailed progress log with personal decisions, the idea backlog, and personal working instructions.
- If `private/` exists, read `private/CLAUDE.md` at the start of every session (it is imported below) and follow it; it also says which other private files to read.
- Personal data goes only into `private/`, never into tracked files, commit messages, GitHub issues or pull requests: learning goals, exam or immigration plans, phone models and serial numbers, IP addresses, user names, local paths, real email addresses, screenshots or logs from a personal phone, and anything from study data.
- Before every commit, check the diff for such data.

@private/CLAUDE.md

## Non-negotiable rules
1. **Never lose the user's data.** No destructive Room migrations (never `fallbackToDestructiveMigration`). Every schema change = a Migration + a migration test + schema version bump, with exported schemas committed. The app makes an automatic backup before a migration runs on a device.
2. **No secrets in code or git.** API keys are typed into the app's Settings and stored encrypted with Android Keystore. Never hardcode keys, log them, or put them in backups. `.gitignore` must cover `private/`, `local.properties`, `*.jks`, `*.keystore`, `keystore.properties` and any `secrets*` files.
3. **AI never changes cards silently.** AI-created or AI-edited content goes to the AI Inbox for approval (SPEC §6.6), unless auto-accept is turned on for that kind. AI never deletes anything, and it never replaces or removes a picture or recording the owner added (camera, gallery, paste, own recording, import) unless the owner approved that very replacement (`NoteRepository.updateNote(replaceMyMedia = true)`; auto-accept never does).
4. **Check external APIs before using them.** Model names, endpoints and SDKs for Claude and Gemini change often. Before implementing or changing an integration, read the current official docs (SPEC §12). Model IDs live in Settings, never hardcoded in logic.
5. **Core study works offline.** Reviewing, adding and editing cards, and backups must not need the internet.
6. **Licenses.** Porting permissively licensed code (e.g. py-fsrs, MIT) is fine; keep its license in `THIRD_PARTY_NOTICES.md`. The same goes for pictures and sounds that ship with the app (e.g. lesson pictures): only from a source whose license fits this public MIT repository, credited there. Don't copy GPL/AGPL code (AnkiDroid/Anki) into this project: the project is MIT-licensed. Reading it for ideas is fine.
7. Ask before adding large or unusual dependencies (Firebase, analytics, crash reporting, heavy ML libraries). No telemetry.

## Tech stack (details in SPEC §3)
Kotlin · Jetpack Compose + Material 3 · Navigation Compose · Hilt · Room (KSP) · DataStore · WorkManager · OkHttp + kotlinx.serialization · Coil · WebView (androidx.webkit) for card rendering · Android TextToSpeech and SpeechRecognizer.
Tests: JUnit, Robolectric + Roborazzi (screenshot tests).
Modules: `:app` (Android) and `:srs` (pure Kotlin/JVM FSRS engine, no Android dependencies).
Use the latest stable versions, managed in `gradle/libs.versions.toml`.

## Commands
Everything runs inside WSL (Ubuntu). Android Studio on Windows is used **only for the emulator**. Don't open or build this project from Windows: it would rewrite `local.properties` with a Windows SDK path.
- **Build, install and open:** `scripts/run.sh` (`--help` for all options).
  - Default: dev app (`io.github.hamidbahreini.remember.dev`) on the emulator if one is running, else on the phone.
  - `--target emulator|phone`, `--serial SERIAL`, `--release` (real app `io.github.hamidbahreini.remember`; on a phone only with `--owner-asked`), `--uitest` (UI test app `io.github.hamidbahreini.remember.uitest`; add `--fresh` to clear its data first), `--no-build`, `--avd NAME` (start a Windows emulator first), `--screenshot out.png` (save a device screenshot after launch), `--devices` (list devices on both adb servers).
  - Emulator: the script uses Windows `adb.exe` and converts the APK path with `wslpath -w`. Gradle's `installDebug` uses the WSL adb and can't see the Windows emulator.
  - Phone: plugged into Windows by USB, with USB debugging on, reached through Windows `adb.exe`: `scripts/run.sh --target phone` (the real app: `--release --owner-asked`, only when the owner asked and after a backup). Wireless debugging with the WSL `adb` works as a fallback.
- **Drive the UI on a device:** `scripts/ui.sh -t emulator|phone COMMAND` (see the top of the file): `state`, `focus`, `shot FILE`, `dump`, `has TEXT`, `wait TEXT`, `tap TEXT` (`=TEXT` for an exact match), `tapxy X Y`, `hold TEXT` (long press), `type TEXT`, `clear`, `key back`, `swipe up|down`, `night yes|no|auto`, `lang PKG en|fa`, `start PKG [ACTIVITY]`, `packages`, `jobs PKG` (that app's background jobs and what each waits for).
  - Commands that look at the screen or touch it refuse to run unless one of the project's apps is in front, so the script never reads or touches anything else on the phone.
  - `session start` / `session end`: see "Testing on a phone".
  - Automated walkthroughs set `UI_PACKAGE=io.github.hamidbahreini.remember.uitest`, so they never touch the Dev app, even while someone is studying in it.
- **Speech check** (dev and UI test apps only): `scripts/ui.sh -t phone start io.github.hamidbahreini.remember.uitest io.github.hamidbahreini.remember.dev.TtsCheckActivity` writes one French phrase at several speeds to WAV files in the app's `files/tts-check/` (copy them with `adb.exe exec-out run-as io.github.hamidbahreini.remember.uitest cat files/tts-check/NAME.wav`) and logs their lengths with the tag `RememberTtsCheck`. The app's log tag `RememberTts` shows every spoken text with its speed and duration. This is how speech is checked without ears.
- **Pictures and recordings:** the log tag `RememberSound` shows every recording made and every file played, with its speed and duration. To check "Paste" without another app (dev and UI test apps only): `scripts/ui.sh -t phone start io.github.hamidbahreini.remember.uitest io.github.hamidbahreini.remember.dev.ClipboardPhotoActivity` puts a sideways test photo with GPS and camera data on the clipboard; after pasting, the picture must be upright and its file in `files/media/` must not contain `SecretCam` (see the top of `ClipboardPhotoActivity`). Start it before opening the note editor: it ends on the phone's home screen, and starting the app again closes an open editor. On a phone, don't test recording, the camera or the gallery yourself: they would record the room or show personal photos. Use the emulator (its camera app and photo picker hold no personal data) and ask the owner to try them on the phone.
- **Lesson documents:** `docs/lessons/` holds the full content of each built-in lesson for review. After changing a lesson: `REMEMBER_WRITE_LESSON_DOCS=1 ./gradlew :app:testDebugUnitTest --tests '*LessonDocTest*'` (without the variable the test only checks the files are up to date).
- **Daily backups** (SPEC §9): in the app's `files/backups/daily/`, their media in `files/backups/media/` (`run-as` works for the dev and UI test apps). The job is WorkManager's, in the JobScheduler namespace `androidx.work.systemjobscheduler` (`scripts/ui.sh -t phone jobs PACKAGE` shows its job number and what it waits for; not `dumpsys jobscheduler` itself, which lists every app's jobs). `adb shell cmd jobscheduler run -f -n androidx.work.systemjobscheduler PACKAGE JOB_ID` starts it, but WorkManager skips a daily job that is not due yet. On the emulator only, move the clock ahead first (`settings put global auto_time 0`, `cmd alarm set-time MILLIS`) and put it back afterwards (`settings put global auto_time 1`). Never change the clock of a phone.
- **Check a backup file on the computer** with the check a restore runs (every file's SHA-256, SQLite integrity, schema version, counts): `REMEMBER_CHECK_BACKUP=/path/to/backup.zip ./gradlew :app:testDebugUnitTest --tests '*BackupFileCheckTest*' --rerun`; the result and the counts are in the test's output in `app/build/test-results/`. For backups saved with "Back up now" (a daily backup keeps its media apart).
- **Uploads to Google Drive** (SPEC §9.1): the log tag `RememberDrive` shows each upload's steps (its notes, cards and answers, files sent with their sizes, "complete in Drive", files moved to Drive's trash), each try's result, and each restore's download (how many pictures and recordings came from Drive, how many were in the app already); never a token or an account. The job is WorkManager's unique work `drive-upload` (`scripts/ui.sh -t phone jobs PACKAGE`). The log tags `WM-*` are shared by every app on the phone: record only `RememberDrive`.
- **Model comparison** (dev app only, it needs the key typed into it): `scripts/ui.sh -t phone start io.github.hamidbahreini.remember.dev io.github.hamidbahreini.remember.dev.ModelCompareActivity` (extras `--es models "a,b,c" --ei rounds N --ei pause SECONDS`) asks each model the same "Is my sentence correct?" checks and one "Explain this", the way the app asks them, and writes every try with its answer and times to `files/model-compare/results.jsonl`; the log tag `RememberModelCompare` shows only times and problems. Nothing goes into the database. See the top of `ModelCompareActivity`.
- **Card gallery** (every built-in note type, front and back; dev and UI test apps only): `scripts/ui.sh -t emulator start io.github.hamidbahreini.remember.uitest io.github.hamidbahreini.remember.dev.CardSampleActivity --ei page N` (N = 0–4), then `shot`. Host tests can't draw card content, so this is how templates are checked.
- Build: `./gradlew assembleDebug` (dev app) · `./gradlew assembleUitest` (UI test app) · `./gradlew assembleRelease` (real app)
  - The real app is signed with the owner's key in `~/.remember-keys/` (or the older `~/.yaad-keys/`; keystore + `keystore.properties`), outside the repo (README, "Signing"). Never copy it into the project, print its password, or create a new key: an app signed with another key can't update the installed one.
- Unit tests: `./gradlew test`
- Screenshot tests (Roborazzi, en/fa × light/dark): record `./gradlew recordRoborazziDebug`, check `./gradlew verifyRoborazziDebug`. Reference images live in `app/src/test/screenshots/` (generated from test data).
  - A new screen gets a test like `HomeScreenScreenshotTest`, using `captureScreen(name, variant) { … }`.
- Everything at once: `./gradlew assembleDebug assembleUitest assembleRelease test lint verifyRoborazziDebug`
- Lint: `./gradlew lint`
- FSRS golden test vectors (only after a py-fsrs version change): see the top of `tools/fsrs-golden/generate.py`. They are written to `srs/src/test/resources/fsrs6-golden.json`, and `Fsrs6ParityTest` replays them.
- List devices: `scripts/run.sh --devices` (WSL adb and Windows adb.exe; `adb.exe` is not on PATH)

## Testing on a phone
Features are verified on the phone by Claude, not left to the owner.
- **Start every on-device session with `scripts/ui.sh -t phone session start` and end it with `session end`.** Start turns on Do Not Disturb (so no notification pops up during the test) and remembers Do Not Disturb, media volume and dark theme; end puts all three back. A timer on the phone puts them back after 60 minutes (`UI_SESSION_MINUTES`) if the session is never ended, for example when the cable comes loose; starting again during a long session starts the timer anew.
- **The phone** is the one named in `private/phone-serial` (one line; kept out of the repository). With that file, the scripts use that phone and no other, and stop if it is not connected. If Do Not Disturb can't be turned on, ask the owner to do it. Start refuses while the phone is in use (anything but the home screen or the UI test app in front): then ask.
- **The real app (`io.github.hamidbahreini.remember`) holds the owner's real study data.** Never uninstall it, clear its data, or run tests against it. Update it only when the owner asks (for example at the end of a phase), never automatically after a task, and always after a backup; `scripts/run.sh --release` refuses a phone without `--owner-asked`.
- **The Dev app (`io.github.hamidbahreini.remember.dev`)** gets updates as before. Treat its database like the real one (schema changes need a Migration), and never wipe it without asking.
- **Automated on-device tests run against the UI test build** (`io.github.hamidbahreini.remember.uitest`, "Remember UI Test"): `scripts/run.sh --uitest`. Its data can be created and cleared freely.
- The system file picker (to save a backup, or choose one to restore) may be finished by the scripts with `UI_ALLOW_PICKER=1`, only for a picker one of the project's apps opened, and never to browse the phone's files.
- Drive the UI yourself (`scripts/ui.sh`: screenshots, `uiautomator dump`, taps, text input, and/or instrumented UI tests) and **look at every screenshot you take**. Delete the test decks you create. Screenshots and logs from the phone stay outside the repository.
- If you change a phone setting for a test (for example dark mode), put it back afterwards.
- **Never leave the phone offline.** A test that needs airplane mode or Wi-Fi off uses `scripts/ui.sh -t phone net off wifi|airplane|all [MINUTES]`, never `cmd wifi` or `cmd connectivity` directly: it saves airplane mode, Wi-Fi and Android's memory of "Wi-Fi in airplane mode", starts a timer on the phone that puts them back after MINUTES (default 3, at most 10), and only then goes offline. `net back` puts the network back at once (do it as soon as the test allows); `session end` does too. `all` turns Wi-Fi off before airplane mode, because turning Wi-Fi off or on during airplane mode changes that memory.
- If the phone is locked or its screen is off, ask the owner to unlock it. Never try to get around the lock.
- Ask the owner only about things you can't check yourself (for example how the audio sounds), and say exactly what to look or listen for.

## Definition of done (every task)
Builds without errors · relevant tests added and passing · no new warnings that matter · all UI strings in resources (fa + en) · RTL checked on new screens · screenshot tests recorded for new or changed screens (en/fa × light/dark) **and the images looked at by Claude** · after every card template change: screenshots of **every built-in note type on the emulator** in all four states (en/fa × light/dark), looked at by Claude, because host tests don't render card content · `docs/PROGRESS.md` updated (and the private log, if it exists) · no personal data in the diff · committed.
