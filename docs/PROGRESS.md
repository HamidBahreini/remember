# Remember — Progress

The public roadmap and status. Requirements are in `SPEC.md`; the plan of phases is SPEC §10.
(The owner's detailed log, with personal decisions and device notes, is kept outside the repository.)

## Status
- **2026-11-29:** the app was renamed from "Yaad" to "Remember" (application ID `io.github.hamidbahreini.remember`).
- **Phase 0 (setup):** done.
- **Phase 1 (offline study core):** done; approved by the owner on 2026-12-05 (the last checklist items are checked on the next phone).
- **Phase 2 (data safety):** part 1 done: local backup and restore, and the study data moved into the real app on the owner's phone (2026-12-05). Part 2 (automatic backups, also to Google Drive) approved on 2026-12-05 and in progress.
- **Tests:** 58 in `:srs`, 492 in `:app` (224 of them compare screenshots in English/Persian × light/dark).

## Phase 0 — Setup
- [x] 0.1 Toolchain (JDK 21, Android command-line tools, SDK packages).
- [x] 0.2 Git repository, `.gitignore`, `.gitattributes`.
- [x] 0.3 Gradle skeleton: wrapper with checksum, version catalog, `:app` and `:srs`.
- [x] 0.4 `:srs` module (pure Kotlin/JVM).
- [x] 0.5 `:app` module: Compose, Material 3, Hilt, RTL-ready theme, English and Persian.
- [x] 0.6 Build variants and release signing (the keystore stays outside the repository; see README).
- [x] 0.7 Screenshot tests (Roborazzi on Robolectric).
- [x] 0.8 `scripts/run.sh` (build, install and open on the emulator or a phone).
- [x] 0.9 Docs and `THIRD_PARTY_NOTICES.md`.
- [x] 0.10 Quality gate: build, tests, lint, screenshot checks.
- [x] 0.11 Running on the emulator and on a phone.

## Phase 1 — Offline study core
### 1A. Scheduler engine (`:srs`)
- [x] 1.1 FSRS-6 port from py-fsrs (MIT).
- [x] 1.2 Parity tests against golden vectors generated with py-fsrs.
- [x] 1.3 Study calendar (day start hour), queue and reviewer.

### 1B. Data layer (Room)
- [x] 1.4 Schema v1 (study-core tables) with exported schemas and safety guards.
- [x] 1.5 Repositories, starter presets ("Français", "English") and built-in note types.

### 1C. Card rendering
- [x] 1.6 Template engine and HTML sanitizer.
- [x] 1.7 WebView card renderer: no JavaScript, no network, local media only.

### 1D. Screens
- [x] 1.8 Home: deck tree with today's counts, create/rename/delete decks, study options (presets), exam-date countdown.
- [x] 1.18 First built-in lesson "01 être & avoir (présent)" with a deck introduction (content: `docs/lessons/01-etre-avoir.md`).
- [x] 1.9 Review screen, core: show answer, four ratings with their intervals, undo, bury, suspend, autoplay.
- [x] 1.12 Text-to-speech, core: per-language engine choice, play buttons, missing-voice warning.
- [x] 1.19 Speech speed per language (Settings) and a slow-replay button next to every play button.
- [x] 1.10 Note editor: "Add note" in a deck's menu and "Edit note" while studying; note type, deck (editing can move the note), one field per field of the type in its own text direction, a […] button that turns selected words into a gap, tags, the cards the note will make with a preview (question and answer), and the history of the note: an older version can be loaded and saved again. Pictures and recordings come with 1.11.
- [x] 1.13 Browse: all notes (or one deck's) with search that ignores accents, filters (deck, tag, state, flag, added today, no picture), five orders, and changes to many notes at once: move, add or remove tags, set aside or bring back, flag, and delete with a confirmation and Undo. Flags can also be set while studying.
- [x] 1.11 Media: pictures from the camera, the gallery or the clipboard (upright, at most 1024 px, WebP, deduplicated, and without EXIF/GPS or any other metadata), audio recording with playback at 1.0× and 0.6× on cards and in the editor, and a cleanup of unused files in Settings that keeps everything older versions of notes still use.
- [x] 1.20 Editor, after use on a phone: one Picture field for French words (the second one, "MyPhoto", is gone; database version 2 moves its pictures into Picture and keeps a replaced picture in the note's history), protection of the owner's own pictures and recordings from AI changes by where each file came from, a gender choice (masculine / feminine / none) that is filled in from the article, friendly field labels for the built-in note types, and pictures shown in a note's history.
- [x] 1.21 Record and compare: on the answer side of a card with audio, record yourself saying the answer; the model audio plays, then your recording; "Replay both" and "Record again". Only the latest attempt per card is kept, as a temporary file that is deleted when the session ends.
- [x] 1.14 Note type manager (Home ⋮ → Note types): copy a built-in type; in the copy, edit the name, the fields (add, rename, move, direction, remove), the card layouts (question and answer templates, on/off, add, remove) and the CSS, with a preview that follows the typing. Changes never lose content: renamed fields are renamed in the notes and their history, and fields with content or layouts with cards can't be removed.
- [x] 1.15 Statistics, daily goal and streak: the goal is "finish today's cards" by default, or a number of minutes; the streak counts goal days and forgives one missed day in seven (a setting); Home shows both. The statistics screen has today's numbers, minutes per day for 14 days, the average seconds per card, a 14-day workload forecast with a hint when a day goes over 30 minutes, true retention over 30 days per deck, and cards by state, for all decks or one language.
- [x] 1.16 Settings: app language and theme (as the phone, light, dark), daily goal, audio autoplay, the hour a study day starts, a voice per language (French: France by default or Canada; English: United States or United Kingdom) with a sample button and steps to install a missing voice, speech speed, pictures and recordings, and a learner profile for the later AI features. A voice counts as installed only if it is of that country and works offline; until the chosen one is installed, the language's default voice reads.

- [x] 1.22 Second built-in lesson "Français › Vocabulaire › 01 La maison et la vie quotidienne": 30 everyday nouns as French Word notes (article, gender, English meaning, IPA, a short sentence with its translation, a note, audio by text-to-speech) with a picture each, and an introduction to the articles and the few reliable gender endings. Lessons can now bring pictures: they ship in the app and are copied into the media folder when the lesson is added. The pictures are from Microsoft's Fluent UI Emoji (MIT, credited in `THIRD_PARTY_NOTICES.md`). The French was checked twice; the content for a further reviewer is in `docs/lessons/vocabulaire-01-la-maison.md`.
- [x] 1.23 "01 La maison" version 2, after a second reviewer found no errors and made four suggestions: *la clé* no longer stands among the words without a final -e, the introduction says that many speakers say *un* with /ɛ̃/, the two cards whose sentences use *de l'eau* and *du pain* explain *du / de la / de l'* in a short note, and *la fille* mentions *ville* and *mille*. Version 3 adds the same note to point 1 of the introduction, which also uses *de l'eau froide*. An installed lesson is updated in place (notes the owner hasn't edited, and the introduction while it is still the app's).
- [x] 1.24 Study option "Mix new cards from sub-decks" (on by default): when a deck with sub-decks is studied, its new cards take turns between the sub-decks, so "Français" gives grammar and vocabulary in turn within its 15 new cards a day. The next new card comes from the sub-deck that has introduced the fewest today, so the turns hold across answers, sessions and a sub-deck studied alone. Reviews are not affected. Database version 3 adds the option to the presets (a Migration with its test; every existing preset gets it turned on).
  - [x] Found while testing it on a device: the safety copy before a database update read the schema version only from the header of the main database file. SQLite keeps recent changes in its "-wal" file and writes them back later, so that header can be out of date: a database that had never been written back looked empty (no copy was made), and one that was already updated could look old (a copy at every start, pushing the real one out). The version is now read through SQLite itself, over a read-only connection. Checked on the emulator: version 2 data from the previous build gets exactly one copy before the update, none at later starts. Then on a phone: the dev app, which holds real study data, updated to version 3 with exactly one safety copy (identical to the database before the update); compared row by row, every card, schedule, answer and picture is unchanged, and only the lesson's notes and introduction were updated.

### 1E. Wrap-up
- [x] 1.17 Phase check: all strings in English and Persian, RTL pass, screenshots reviewed, lint clean, tested on a phone.
  - [x] Strings: every text of the app is in the resources, in English and Persian, with the same placeholders. A mistake in a card layout is now explained in the app's language (it was English only).
  - [x] All 45 screens reviewed in all four combinations (English and Persian, light and dark), plus every built-in note type on the emulator in Persian and dark. Fixed: French or English text inside a Persian sentence keeps its own punctuation (the note history, names in dialogs and messages, template codes in help texts).
  - [x] Lint clean and no compiler warnings (the speed slider moved to the current Material 3 API).
  - [x] Found by starting the release build on the emulator: the app could freeze at startup, because the "study day starts at" setting was read by blocking the main thread. The setting is now read in the background and the first screen waits for it; a test keeps blocking calls out of the app's code. Questions to the speech engines no longer run on the main thread either.
  - [x] Tests no longer disturb each other: screen tests stop their view models before the database closes.
  - [x] Tested on a phone: the update installs over the dev app with its data unchanged, fresh and repeated cold starts, and a walk through the UI test app (settings, voices, a card with answer, rating and undo, browse, statistics, note types, Persian, dark).
  - [x] Found on the phone: a phone can have two speech engines, and a voice must be installed in the one that offers it. Settings now names that engine under a voice that is not downloaded yet. An engine that has not loaded its voice list yet is asked again, so a missing voice can't look installed for a moment.

## Phase 2 — Data safety
### Part 1: local backup and restore, and the move into the real app (SPEC §9)
- [x] 2.1 Backup file: a zip with `manifest.json` (app and schema version, row counts, size and SHA-256 of every file), a consistent database snapshot (`VACUUM INTO`), `media/` (pictures and recordings) and `settings.json` (never API keys). "Back up now" saves it where the owner chooses with the system file picker; the saved file is read back and checked.
- [x] 2.2 Restore from a file: the file is checked before anything changes (manifest, checksums, schema version, database integrity, row counts) and its contents are shown; a safety backup of the current data is made; the data is replaced while the database is closed (at the next start); older backups are brought up to date by the usual migrations. Afterwards the app shows what arrived next to the numbers in the manifest. Safety backups are listed in the app and can be restored, which undoes a restore.
  - Both under Home ⋮ → Backup and restore. A restore that can't be put in place at startup is explained on its own screen and tried again. Reading a database to check it never lets Android delete a damaged file (its default reaction).
- [x] 2.3 Rehearsal on the emulator: the dev app with studied cards, pictures and recordings → backup → a fresh real app → restore → the same rows (cards, schedules, review history), media and settings, compared file by file and row by row.
  - Done on 2026-12-05: the dev app with 10 answers, a camera photo, a recording and a changed setting → backup (checked in the app and by an independent script) → a fresh real app → restore → the app restarted by itself and reported every number as arrived. A backup made by the real app afterwards is identical to the dev app's, table by table, file by file (SHA-256) and setting by setting, and Home shows the same numbers in both.
- [x] 2.4 Device tools: the scripts work with one configured phone (kept outside the repository) and never fall back to another one; a phone session's Do Not Disturb turns itself off after a time limit if the session is not ended; the scripts can finish a system file picker that one of the project's apps opened.
  - The Do Not Disturb timer was checked on the emulator: with the adb connection cut, it turned Do Not Disturb off after the time limit; after a normal end it did nothing. `run.sh --release` refuses a phone without `--owner-asked`.
- [x] 2.5 The move with real data: a backup of the dev app on the old phone, copied to the computer and checked; on the new phone, the real app with that backup restored, checked against the old phone (cards, review history, pictures, today's counts). The dev app on the old phone is left as it is.
  - [x] Old phone (2026-12-05): the dev app updated with its data in place, a backup made with the app's own feature, copied to the computer, and checked: complete and intact, its database identical row by row to a copy taken before the update, its media identical by checksum. Nothing on the old phone was deleted.
  - [x] New phone (2026-12-05): the real app installed and the backup restored (report: every number arrived, settings included); Home shows the same counts as the old phone, deck by deck; a backup made by the real app afterwards is identical to the old phone's, table by table (all answers), file by file (SHA-256) and setting by setting. The dev and UI test apps are installed with test data only.

### Study changes asked for after the move (2026-12-05)
- [x] 2.9 Daily goal and streak: the day counts as soon as every review due today and every one of today's new cards was answered at least once. Cards in their short learning steps (minutes) don't hold it back any more, and "cards left today" counts only what the goal needs.
- [x] 2.10 Learn ahead: checked that a learning card that is not due never comes before a waiting review or new card (it doesn't; what came back at once was "learn ahead", which showed a learning card up to 20 minutes early once nothing else was left). It is now a setting (Settings → Studying: off, 5, 10 or 20 minutes; off by default). Until the next learning card may come, the study screen shows "Next card in mm:ss", counting down, and goes on by itself. Fixed on the way: the old "come back in N minutes" timer stopped itself before the card appeared, and it could have played audio while the app was in the background; the countdown now runs only while the screen is visible.

### Maintenance
- [x] 2.11 Compose BOM 2026.11.01 → 2026.12.00 (Compose UI 1.13.0 → 1.13.1; Material 3 stays 1.5.0). All tests pass, all 200 screenshots are unchanged, lint is clean again; checked in the dev app on a phone (study, settings, statistics, note types, backup, browse). The real app gets it with its next update.

### Part 2: automatic backups, also to Google Drive (approved 2026-12-05)
**What was checked (2026-12-05, Google's official pages):**
- Android gets a Drive token with `AuthorizationClient` from `play-services-auth` 22.0.0 (Google Sign-In is gone from it). Consent is asked once; afterwards the token comes without any screen. No refresh token is kept on the phone. Not stated officially: that this works from a background job. If consent is needed again, the job can't show it, so it waits until the app is opened.
- The scope `drive.file` is **non-sensitive**: the app sees only the files it created. Hidden app storage (`appDataFolder`) would hide the backups from the owner, so it is not used.
- **The Google Auth Platform has a "Personal" user type:** only the Google account that created the project can authorize; no app verification, no "unverified app" screen, and none of the 7-day expiry of "Testing" apps. It is a one-time choice per project. (Not used in the end: it was not offered for this project; see decision 2.) An Android client is one package name plus one SHA-1, so the dev app needs its own client. The Drive API must be turned on in the project.
- **External apps in production** (checked 2026-12-05): with only non-sensitive scopes, verification is not mandatory and there is no user cap and no "unverified app" screen. The Branding page needs a home page, a privacy policy and terms of service on an authorized domain; the home page must describe the app and link to the privacy policy. Until the brand is verified (which needs the domain verified in Google Search Console), the consent screen shows the app's domain rather than its name. The user support email is shown on the consent screen. Google's User Data Policy also asks for a clear notice in the app before access is requested.
- Writing to Drive through the system file picker in the background is not reliable (Drive can't be chosen as a folder; no official statement), so the REST API is proposed.
- Uploads: one request for files up to 5 MB, resumable above. Backups go into a folder the app creates. Deleted old backups go to the Drive trash for 30 days.

**Tasks:**
- [x] 2.12 Automatic daily backup in the app's storage (WorkManager), also when the app is not open; kept 7 daily + 4 weekly + 6 monthly; listed on the backup screen and restorable. No internet, no Google account needed. A daily backup holds only the database, the settings and the manifest; the manifest lists the pictures and recordings it needs by SHA-256, and the app keeps one copy of each of those in a store of its own (SPEC §9), so every kept backup stays restorable, whatever happens to the media folder later.
  - Backup and restore → "Daily backups": a switch (on by default), the last one, every kept one with "Restore", and the space they take. A run that failed is shown there with its reason until one succeeds (Home gets it with 2.15). The job runs once a day while the phone has enough free storage; a run less than 20 hours after the last backup does nothing.
  - "Back up now" still writes a complete file (format version 1, readable by older versions of the app). The daily backups use format version 2, which older versions refuse as too new instead of restoring them without media.
  - WorkManager adds four ordinary permissions: keep the phone awake while a job runs, restart the job after a reboot, foreground service, and network state (read only; no internet).
  - Checked on the emulator (2026-12-05): the first daily backup a second after the app started, checked on the computer (database intact, every media file in the store equal to the app's by SHA-256); one made with the app closed, after moving the emulator's clock a day ahead (Android started the app for the job); restoring a daily backup undid an answer given after it (report: everything arrived); the switch removes the job and adds it again. On a phone (the dev app, test data): the first daily backup, checked the same way.
- [x] 2.13 Google Cloud setup, done by the owner with step-by-step instructions (about 15 minutes): user type External, Drive API on, the `drive.file` scope, Android clients for the real app (release key) and the dev app (debug key), the Branding page, then "Publish app" (in production). A README section for people who build the app from source.
  - [x] Done by the owner (2026-12-05): audience External, `drive.file` added, both Android clients created.
  - [x] The website for the Branding page, on GitHub Pages from `docs/`: a home page, the privacy policy and the terms of service (https://hamidbahreini.github.io/remember/).
  - [x] Branding filled in and the app published (the owner, 2026-12-05). The brand is not verified, so Google's consent screen shows the domain instead of the name; that is enough for now.
  - [x] README, "Google Drive backups (your own Google Cloud project)": the steps for people who build and sign the app themselves.
- [x] 2.14 Connecting Drive on the backup screen: first a short notice in the app of what the app will do in Drive, with a link to the privacy policy; then Google's consent screen once, the account shown, "Disconnect". Internet permission added; the app uses the network only for Drive, and only once connected. If a build has no client registered, the app says so with the setup steps.
  - Backup and restore → "Google Drive": "Connect Google Drive" opens the app's own notice (the folder it makes, what it uploads, that it reads and deletes only its own files and sees nothing else, a link to the privacy policy), then Google's screen (account and consent). Connected: the account's email address, the folder, and "Disconnect" (asks first; Google is asked to take back the access; the backups in Drive stay). Uploads come with 2.15.
  - Google Play services (`play-services-auth` 22.0.0, `AuthorizationClient`) gives the token; the app stores no token, only the email address and the folder id, which belong to the installation (never in a backup, kept by a restore). The Drive calls (`about.get`, find or create the folder) use OkHttp 5.5.1. Each app has its own folder: "Remember backups", "Remember Dev backups", "Remember UI Test backups".
  - A copy of the app Google doesn't know (no Android client for its package name and signing key, or the Drive API off) gets "Google Drive is not set up for this app" with its package name, its SHA-1 and a link to the README steps.
  - Checked on the phone (Remember Dev, 2026-12-05): connected with Google's screen; disconnected (Google took the access back); connected again: the app found its folder from before, so taking access back doesn't lose the app's own files and no second folder is made. Remember UI Test (no client on purpose): Google answers status 8 with `UNREGISTERED_ON_API_CONSOLE`, not the "developer error" expected; the app now recognizes it.
- [ ] 2.15 Upload after each automatic backup to the folder "Remember backups" (the dev app: "Remember Dev backups"); Wi-Fi only by default; the same retention; each upload checked against the checksum Drive reports. Each picture and recording is uploaded only once, by its SHA-256; a daily backup on Drive is only the database, the settings and the manifest (SPEC §9.1). The backup screen and Home say when the last automatic backup or upload failed, or when Drive needs to be connected again.
- [ ] 2.16 Restore from Drive: the backups in the folder, newest first; the same check, confirmation and safety backup as a restore from a file. A fresh installation offers "Restore from a backup" on its first start.
- [ ] 2.17 Rehearsal in the dev app on the phone: connect, automatic backup and upload, no network, consent taken back, a backup deleted on Drive, restore from Drive.
- [ ] 2.18 The real app gets it when the owner asks (backup first); the owner connects Drive once.
- Later, not in this plan: export and import (CSV per deck, full JSON; was 2.8). Encrypting backups with a passphrase: not now, kept as an idea for later.

**Decisions (the owner's answers, 2026-12-05: every recommendation taken):**
1. **How to reach Drive:** the Drive REST API with `drive.file`. (The system file picker can only overwrite one file, and background writes through it are unreliable.)
2. **The Google Cloud project:** user type **External**, published **in production** (changed by the owner on 2026-12-05: "Personal" was not offered for this project, and other people should be able to use Drive backups too). **Any Google account can connect, and each person's backups go only to that person's own Drive**; nothing goes to the developer. `drive.file` is non-sensitive, so no verification is required and there is no user cap. Others use the release build signed with the owner's key (the Android client matches the package name and that key); people who build the app themselves need a Cloud project of their own (README).
3. **New dependencies:** `play-services-auth` 22.0.0 and WorkManager.
4. **Internet:** the app's first network permission, used only for Drive and only once connected.
5. **Schedule:** once a day; uploads on Wi-Fi only; no waiting for the charger; the local backup runs regardless.
6. **Retention:** 7 daily + 4 weekly + 6 monthly, in the app and on Drive. Pictures and recordings are kept once each by their SHA-256 (uploaded to Drive once), so a daily backup is only the database, the settings and the manifest.
7. **The dev app on Drive:** its own client and its own folder ("Remember Dev backups").
8. **Failures:** shown on Home and on the backup screen; no Android notifications for now.
9. **First start of a fresh installation:** offers "Restore from a backup".
10. **The Phase 2 acceptance test** (back up to Drive, clear the app's data, restore, everything identical) runs in the dev app with test data, never in the real app.
- **No encryption for now** (kept as an idea for later).

## Later phases
See SPEC §10: AI foundation and Ask AI (3), AI Inbox and card generation (4), AI pictures and TEF listening/reading (5), voice tutor and TEF speaking (6), drills, TEF writing and a full mock exam (7), optional extras (8).
