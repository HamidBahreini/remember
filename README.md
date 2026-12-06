# Remember

Remember (in Persian: یاد) is an Android app for learning French and English. It is a spaced-repetition flashcard app, like AnkiDroid, with built-in lessons, text-to-speech, and, later, AI help from Claude and Gemini that runs on your own API keys.

It is built for one learner on one phone: no account, no server, no ads, no tracking.

Website: [hamidbahreini.github.io/remember](https://hamidbahreini.github.io/remember/) · [Privacy policy](https://hamidbahreini.github.io/remember/privacy.html) · [Terms of service](https://hamidbahreini.github.io/remember/terms.html)

> **Status: early development.** Phase 1 of 8 (the offline study core) is done. Phase 2 (data safety) is in progress: backup files, restore and daily backups in the app work; backups to your own Google Drive come next. See [`docs/PROGRESS.md`](docs/PROGRESS.md) and the full plan in [`SPEC.md`](SPEC.md).

## Screenshots

| Decks | Lesson introduction | Listening card | Gap sentence | Settings | Persian, dark |
|---|---|---|---|---|---|
| ![Home with the deck list](docs/images/home.png) | ![Lesson introduction with play buttons](docs/images/lesson-intro.png) | ![Back of a listening card](docs/images/listening-card.png) | ![Back of a gap-sentence card](docs/images/gap-card.png) | ![Speech speed settings](docs/images/settings.png) | ![Home in Persian with the dark theme](docs/images/home-fa-dark.png) |

Taken on the Android emulator with fresh app data.

## Features

**Working now**
- **Spaced repetition with FSRS-6**, a Kotlin port of [py-fsrs](https://github.com/open-spaced-repetition/py-fsrs) that matches it on 6,854 test reviews. Learning steps, daily limits, one card per note a day, difficult-card (leech) handling, and a study day that starts at 4:00.
- **Decks and sub-decks** with editable study presets ("Français": 15 new cards a day; "English": 5). Studying a deck with sub-decks mixes their new cards, so lessons of different kinds take turns.
- **Cards drawn from HTML templates** in a locked-down WebView: no JavaScript, no network, only the app's own media. Built-in note types: French word (with picture, gender colours and audio), minimal pair, phrase, gap sentence (cloze) and error fix.
- **Text-to-speech** with the phone's own voices: a speed per language (French 0.85×, English 1.0× by default) and a 🐢 button next to every ▶ that reads slowly.
- **A built-in French lesson**, "être & avoir (présent)": an introduction with both conjugation tables, IPA and notes on liaison and enchaînement, then listening, say-it and gap-sentence cards. The full content is in [`docs/lessons/01-etre-avoir.md`](docs/lessons/01-etre-avoir.md).
- **A built-in vocabulary lesson**, "La maison et la vie quotidienne": 30 everyday nouns with their article, gender, IPA, a short sentence and a picture each, and an introduction to le/la/l'/les, un/une/des and the few gender endings you can trust. The full content is in [`docs/lessons/vocabulaire-01-la-maison.md`](docs/lessons/vocabulaire-01-la-maison.md). The pictures are from Microsoft's Fluent UI Emoji (MIT).
- **Your own notes:** add and edit them with a preview of their cards and a history of every change. Pictures come from the camera, the gallery or the clipboard (paste a picture copied in a browser); recordings are made in the app and play at normal speed or slowly. For French words the gender is filled in from the article.
- **Record and compare:** on the answer side of a card with audio, record yourself, then hear the model and your own voice one after the other. Nothing is kept after the session. Browse all notes with a search that ignores accents, filters (deck, tag, state, flag, added today, no picture) and several orders; move, tag, set aside, flag or delete many at once (with Undo).
- **Your own note types:** copy a built-in type and change its fields, its card layouts (HTML templates) and its style, with a live preview. Renaming a field keeps the content of your notes.
- **Daily goal, streak and statistics:** the goal is "finish today's cards" (or a number of minutes); the streak forgives one missed day a week. Minutes studied per day, seconds per card, a 14-day workload forecast, and true retention per deck.
- **English and Persian interface** (Persian fully right-to-left), light and dark theme.
- **Settings:** a voice per language (French from France or from Canada, American or British English) with steps to install a missing one, audio autoplay on or off, the hour a study day starts, and a learner profile for the later AI features.
- **TEF Canada exam-date countdown** on the home screen.

**Planned** (see SPEC §10)
- **Backups to your own Google Drive** (Phase 2): automatic daily backups and restore on a new phone, with all cards, review history, media and settings (never API keys). Your data goes only to your own Drive, and the app sees only the files it created there. (Backup files you save yourself and daily backups in the app already work.) Later: CSV/JSON import and export, and Anki `.apkg`.
- Ask AI about a card (Claude or Gemini), AI-suggested cards that wait in an inbox for your approval, AI pictures.
- A voice tutor that writes down your mistakes and turns them into cards.
- TEF Canada practice for all four skills, with a mock exam and unofficial level estimates.

## Privacy
The full [privacy policy](https://hamidbahreini.github.io/remember/privacy.html) is on the website.
- **Your study data stays on your phone.** Cards, review history, pictures and recordings are stored only in the app's private storage. Android's cloud backup and device-to-device transfer are turned off for the app. Backups (Phase 2) are files that you create yourself, in a place you choose, or in your own Google Drive; they never go to the developer or to any other server.
- **No account, no server, no analytics, no telemetry, no ads.**
- **AI features (planned) talk directly to the provider** (Anthropic or Google) from your phone, using your own API key. Nothing goes through any other server. Only the text that a request needs is sent.
- **API keys are never in the code or the repository.** You type them into the app's settings, where they are stored encrypted with Android Keystore. They are never logged and never included in backups.
- **Pictures are stored without their location.** Every picture is re-encoded from its pixels, so its EXIF data (GPS position, camera model, date) is never stored, not even in backups. The app has no camera permission (the camera app takes the photo), and the gallery picker gives it only the picture you pick. The microphone is used only while you record.
- **Cards can't reach the internet.** The card view blocks all network access and runs no JavaScript.
- Text-to-speech uses the voices installed on your phone and works offline once a voice is installed.

## Building

The project is developed in **WSL2 (Ubuntu) on Windows**; Android Studio on Windows is used only for the emulator. Building on plain Linux works the same way. The helper scripts in `scripts/` expect WSL with the Windows `adb.exe`.

1. Install JDK 21 and the Android SDK command-line tools in WSL. Then install the SDK packages:
   ```sh
   sudo apt install openjdk-21-jdk unzip
   # cmdline-tools from https://developer.android.com/studio#command-line-tools-only, unpacked to ~/Android/Sdk/cmdline-tools/latest
   ~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager "platform-tools" "platforms;android-37.2" "build-tools;36.0.0"
   export ANDROID_HOME=$HOME/Android/Sdk JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
   ```
2. Build and test:
   ```sh
   ./gradlew assembleDebug   # the dev app: app/build/outputs/apk/debug/app-debug.apk
   ./gradlew test            # unit and screenshot tests, no emulator needed
   ```
3. Run it: start an emulator in Android Studio on Windows (or plug in a phone with USB debugging on), then:
   ```sh
   scripts/run.sh            # builds, installs and opens the dev app ("Remember Dev")
   ```

There are three app variants, which can be installed side by side:

| Variant | App ID | Name | Use |
|---|---|---|---|
| `release` | `io.github.hamidbahreini.remember` | Remember | the app you study with |
| `debug` | `io.github.hamidbahreini.remember.dev` | Remember Dev | development |
| `uitest` | `io.github.hamidbahreini.remember.uitest` | Remember UI Test | automated tests on a device |

## Signing (your own key)

Release builds are signed with **your own key**, which never goes into the repository. Create it once:

```sh
mkdir -p ~/.remember-keys && chmod 700 ~/.remember-keys
keytool -genkeypair -v -keystore ~/.remember-keys/remember-release.jks -alias remember \
  -keyalg RSA -keysize 4096 -validity 36500
```

Then create `~/.remember-keys/keystore.properties` (use your own passwords and the full path to the keystore):

```properties
storeFile=/home/YOUR_USER/.remember-keys/remember-release.jks
storePassword=...
keyAlias=remember
keyPassword=...
```

Now `./gradlew assembleRelease` builds a signed `app-release.apk`. To keep the files somewhere else, pass `-Premember.keystoreProperties=/path/to/keystore.properties`. Without them, a release build stops with a clear message instead of producing an unsigned app.

**Back up the `~/.remember-keys` folder** (for example on a USB stick). An app signed with a different key can't be installed over the existing one, so losing the key means reinstalling the app and restoring your data from a backup. `.gitignore` excludes `*.jks`, `*.keystore` and `keystore.properties`.

## Google Drive backups (your own Google Cloud project)

The app talks to Google Drive with the `drive.file` scope: it sees only the files it created itself. Google recognizes the app by its **package name and signing key**; no client ID or secret is in the code. So the APKs shared by the project's owner use the owner's Google Cloud project, and an app you build and sign yourself needs a project of your own. Without one, the app says that Drive is not set up for this build and everything else works as usual. Setting it up takes about 15 minutes:

1. In the [Google Cloud console](https://console.cloud.google.com), create a project.
2. **APIs & Services → Library**: enable the **Google Drive API**.
3. **Google Auth Platform → Branding**: an app name and a support email. **Audience**: *External* (or *Internal* in a Google Workspace organization).
   - To use it only yourself, leave it in *Testing* and add your Google account as a test user. Google then asks you to allow access again every 7 days.
   - To publish it (*In production*), Branding also needs a home page, a privacy policy and terms of service on a domain you control. With only `drive.file` (a non-sensitive scope), no verification is needed.
4. **Data Access**: add the scope `https://www.googleapis.com/auth/drive.file`.
5. **Clients → Create client → Android**, once for each app you install:
   - `io.github.hamidbahreini.remember` with the SHA-1 of your release key: `keytool -list -v -keystore ~/.remember-keys/remember-release.jks -alias remember`
   - `io.github.hamidbahreini.remember.dev` with the SHA-1 of the debug key on your computer: `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android`

The UI test app (`.uitest`) has no client on purpose; it is used to test the "not set up" message. A change in Google Cloud can take a few minutes to reach the phone.

## API keys (planned, Phase 3)

AI features use your own keys: a Claude key from the [Claude Console](https://console.anthropic.com) and/or a Gemini key from [Google AI Studio](https://aistudio.google.com). In the app, open **Settings → AI**, paste a key and tap "Test connection". The key is stored encrypted on the phone. Each provider gets a monthly budget, and the app shows usage and estimated cost. **Never put a key in the code, in a file of this repository, or in an issue.**

## Project layout

- `app/`: the Android app (Kotlin, Jetpack Compose, Material 3, Hilt, Room, DataStore, WebView).
- `srs/`: the FSRS-6 scheduler and the study queue, in pure Kotlin with no Android dependencies.
- `scripts/`: `run.sh` (build, install and open) and `ui.sh` (drive the app on a device for checks).
- `tools/fsrs-golden/`: generates the py-fsrs test vectors that the Kotlin port is checked against.
- `docs/`: progress, lesson content and the screenshots above.
- `SPEC.md`: the product and technical specification. `CLAUDE.md`: the rules for [Claude Code](https://claude.com/claude-code), which helps build the app.

## License

[MIT](LICENSE). Third-party code and libraries, with their licenses: [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
