# Remember — Product & Technical Specification (v1.1)

Android app for one learner: spaced-repetition flashcards (Anki-like) + AI tutor (Claude & Gemini) + voice practice + AI images + reliable backups.
Single user, no accounts and no server, sideloaded. Built with Claude Code, phase by phase (§10).

**Changes in v1.1 (2026-11-25):**
- TEF Canada preparation, with NCLC 7+ in each of the four skills as the default goal (§2).
- TEF practice now covers all four skills, plus a full mock exam, a skills dashboard and the exam date (§7.5).
- Optional speaking practice for an IRCC-accepted English test (§7.7).
- Approved decisions P1–P3: build variants and signing (§3, §9); study-core tables first and the new fields (§4).
- Screenshot tests, the dev setup and backup exclusions (§3); data-model clarifications (§4).
- Voice tutor modes for TEF EO A/B and English test speaking (§7.1). The daily task can target my weakest skill (§7.6). References for TEF, IRCC, the English tests and Roborazzi (§12).
- Roadmap updated (§10). Approved decisions P4–P6: the phase placement of the new items, the Phase 1 addition (exam date, practice target) and the 7.5 default target.
- `minSdk = 33` (§3).

**Changes on 2026-12-01:** the French Word type has one picture field: "MyPhoto" is gone, and the AI rule is now about where a picture or recording came from (§5.1, §5.5, §6.6; database version 2 moves existing MyPhoto pictures into Picture). The editor shows friendly field labels and a gender choice that is filled in from the article (§5.4). "Record and compare" on the answer side of cards with audio (§5.3). Study data must be movable from the dev app to the real app (§9).

**Changes on 2026-11-29:** English is the app's default language and the **support language** for learning (§2); Persian is optional. Note type fields renamed to match (§5.1). Decks with cards can't be deleted until backups exist (§5.4). Deck introductions and built-in lessons (§5.3, §5.7). I talk with Claude in English; Claude verifies on my phone itself (CLAUDE.md).
The app was renamed from "Yaad" to **"Remember"** ("یاد" in the Persian UI), with the application ID `io.github.hamidbahreini.remember` (§0, question 8).
Later the same day: a speech speed setting per language and a 🐢 slow-replay button next to every play button (§5.5); the first lesson now starts each form with its listening card (§5.7).

**Changes on 2026-11-25 (Phase 1):** queue rules in §5.2; two deck presets ("Français", "English"); the day start hour is one app setting; `NoteType.kind` and built-in keys; review history is kept when a card is deleted (§4).

---

## 0. Ask me first (setup questions)
Before Phase 0, ask me these in one message, with the defaults shown (answered; the answers are kept in the private notes, not in this repository):
1. My computer's OS (Windows / macOS / Linux).
2. My phone model and Android version (Settings → About phone). Sets `minSdk` (default 26).
3. UI language: Persian, English or both (decided 2026-11-29: both, **English first**; Persian from Settings, with full RTL).
4. Which AI keys I will have: Claude API key (Claude Console) and/or Gemini API key (Google AI Studio). I'll type keys into the app later, never into chat or code.
5. Monthly AI budget per provider (default: Claude $50, Gemini $10; editable later).
6. Do I have existing Anki decks to import? (affects the priority of Phase 8)
7. Which TEF: TEF Canada or TEF IRN (France)? (affects TEF practice content; default TEF Canada)
8. App ID / name (decided 2026-11-29: "Remember", in Persian "یاد"; applicationId `io.github.hamidbahreini.remember`, after the owner's GitHub Pages domain, so it is unique).

Write the answers into the private progress log (`private/PROGRESS.md`) under "Decisions".

---

## 1. Vision & principles
- One place to study: flashcards with spaced repetition, an AI tutor I can talk to, and tools that turn my mistakes into cards.
- Learning first, tool second: every feature must save study time or make practice better. Simple, fast, reliable.
- Data safety comes before features. Offline-first core.
- Human in the loop: AI suggests, I approve.
- Extensible: clean interfaces, so new ideas (new AI providers, practice modes, card types) are easy to add.

---

## 2. Learner profile
Each user sets their own profile in the app (Settings → Profile); it is injected into AI prompts. The app ships with neutral defaults: no personal profile is in the code or in this repository.
- Native language, for example Persian or English.
- **Support language: English by default.** This is the language the learner learns *through*.
  - Meanings, translations, explanations and feedback are in the support language: on cards, in built-in lessons, from the AI, in tutor debriefs and in TEF practice.
  - **Persian is optional:** a setting "Also explain in Persian" (default off; Settings → Profile), plus an optional Persian meaning field on word cards (§5.1). When the setting is on, AI explanations add a short Persian line after the English one.
  - The app's own screens are a separate choice: English by default, Persian from the menu (§3).
- **French:** current level (CEFR), time per day, and a goal.
  - Default goal: **TEF Canada** with **at least NCLC 7 in each of the four skills, separately**: listening (CO), reading (CE), writing (EE) and speaking (EO). IRCC requires the minimum in each of the 4 abilities, so a high score in one skill can't make up for a low one.
  - **Practice target (safety margin):** mock tests and the dashboard aim a little above the minimum.
    - Default: estimated level 7.5 in every skill, configurable 7.0 / 7.5 / 8.0.
    - 7.5 is the app's own decimal scale for estimates, meaning "comfortably inside NCLC 7, not at its lower edge". Official NCLC levels are whole numbers (1–12).
  - **Exam date:** optional; once set, the app shows a countdown (§7.5.7).
- **English:** current level, time per day, and a goal. Default goal: **fluent speaking**.
  - Optional: speaking practice for one IRCC-accepted English test, CELPIP-General, IELTS General Training or PTE Core (§7.7), chosen in Settings (default: none).
- Known difficulties are added to prompts by native language. For Persian speakers learning French: front rounded vowels /y ø œ/, nasal vowels, liaison/enchaînement, spelling↔sound rules, grammatical gender and articles (Persian has neither), verb conjugation (passé composé vs imparfait, subjonctif), listening to fast connected speech.
- The profile also stores:
  - estimated level per skill: French CO/CE/EE/EO from practice and mock tests (§7.5.6), English speaking;
  - a recurring-errors summary (maintained from the Error Log);
  - interests (for conversation topics);
  - the exam date and the chosen English test.

**Express Entry language facts** (background for the TEF Canada and English-test features). From canada.ca, checked 2026-11-25. For planning only: re-check them before relying on them. The app shows them with their source link and "checked on" date, never as advice.
- Federal Skilled Worker: the first official language needs CLB/NCLC 7 in all four abilities. The second official language gives points from CLB/NCLC 5.
- NCLC 7+ in all four French abilities is the minimum for the **French-language proficiency** category draws. It also gives **additional CRS points**: +25, or +50 if English is CLB 5+ in all four abilities.
- Test results must be less than 2 years old, both when the Express Entry profile is created and when the permanent residence application is submitted.
- In the Express Entry profile, TEF Canada results are entered as the **"Équivalence ancien score"** values from IRCC's TEF table, not the "Score / 699" values (§7.5).

---

## 3. Tech stack & architecture
- Kotlin (latest stable), Jetpack Compose + Material 3, single Activity, Navigation Compose.
- DI: Hilt. Async: coroutines + Flow.
- DB: Room with KSP, `exportSchema = true`, schemas committed, migration tests.
- Settings: DataStore. Secrets: Android Keystore (AES-GCM); encrypted values stored in DataStore.
- Background jobs: WorkManager (backups, image-generation queue, AI batch jobs).
- Networking: OkHttp + kotlinx.serialization; SSE streaming for chat. No Firebase by default.
- Images: Coil. Camera/gallery through the Activity Result APIs (TakePicture, PickVisualMedia).
- Audio: MediaRecorder/AudioRecord for recording, Media3 or MediaPlayer for playback, Android TextToSpeech, Android SpeechRecognizer (on-device when available).
- Card rendering: WebView (androidx.webkit + WebViewAssetLoader) with HTML/CSS templates (§5.1).
- Modules: `:srs` (pure Kotlin JVM library: FSRS engine and queue logic, no Android) and `:app`.
- Packages in `:app`: `data/` (db, dao, entities, repositories), `ai/` (providers, prompts, usage, inbox), `media/` (images, audio, tts, stt), `review/`, `tutor/`, `backup/`, `interop/` (import/export), `ui/` (theme, components, screens), `settings/`.
- Key interfaces (so features are swappable):
  - `LlmProvider`: `streamChat(messages, options): Flow<ChatEvent>`, `completeJson(prompt, schema, options): JsonObject`, optional capability `transcribe(audio)`.
  - `ImageGenProvider`: `generate(prompt, options): ImageResult`.
  - `SpeechToText`: Android implementation first, provider-based later.
  - `TtsEngine`: Android implementation first.
  - `RealtimeVoiceSession`: later (Gemini Live, Phase 8).
  - `Importer` / `Exporter`: CSV and JSON first, APKG later.
  - `Scheduler` (in `:srs`): FSRS-6 now; a newer FSRS version can be added later.
- Feature flags (Settings → Experimental) for new or unstable features.
- UI in English (default) and Persian, with full RTL support for Persian. Text direction is set per card field (French/English LTR, Persian RTL, or automatic). Names I typed myself (decks, presets) keep their own direction in both interfaces. Text of another direction inside a sentence (a French sentence, a name or a template code in a Persian sentence) is isolated, so its punctuation stays with it (`embedded()`).
- **`minSdk = 33`** (Android 13), the Android version of the development phone. The app uses Android 13 features directly (e.g. the built-in per-app language), with no code paths for older versions.
- **Build variants** (decision P1):
  - `release`: the real app I use every day (`io.github.hamidbahreini.remember`, "Remember"), signed with my personal keystore (§9).
  - `debug`: the dev app (`io.github.hamidbahreini.remember.dev`, "Remember Dev"). It installs side by side, so experiments never touch real data.
- **Tests:**
  - JUnit unit tests, FSRS parity tests (§5.2) and Room migration tests (CLAUDE.md rule 1: never lose my data).
  - **Screenshot tests** with Roborazzi (on Robolectric, runs on the computer without an emulator).
    - Every screen is captured in en and fa × light and dark. Reference images are committed.
    - After every UI change, Claude records the images again and looks at them.
    - To verify in Phase 0: that fa/RTL is picked up through Robolectric qualifiers (e.g. `+fa`). If Compose doesn't pick it up, the test sets `LocalLayoutDirection` explicitly.
  - WebView card content does not render in host tests (confirmed in Phase 1: a card is an empty area there). Cards are checked on the emulator and the phone, with the sample cards of the dev app (`CardSampleActivity`).
- **Dev setup:**
  - The build runs in WSL2 (Ubuntu).
  - The emulator runs on Windows (Android Studio); `scripts/run.sh` reaches it with Windows `adb.exe`, converting the APK path with `wslpath -w`.
  - The phone is plugged into Windows by USB and reached with Windows `adb.exe`. Wireless debugging with the WSL `adb` also works, as a fallback.
- **Platform backup off; secrets separate:**
  - The app's own zip backups (§9) are the backup mechanism.
  - Android Auto Backup and device-to-device transfer are off: `android:allowBackup="false"`, plus `dataExtractionRules` that exclude everything.
  - Secrets (API keys) live in their own DataStore file, apart from normal settings. If a key can't be decrypted (e.g. the Keystore key is gone), the app treats it as not set and asks me to type it again, without crashing.

---

## 4. Data model (Room)
Phase 1 creates only the study-core tables: Deck, DeckConfig, NoteType, Note, NoteVersion, Card, ReviewLog and Media.
The other tables are added in their own phases, each through a Migration with a migration test (decision P2).
- `Deck(id, name /* hierarchy with "::", e.g. "Français::Vocab" */, language fr|en|other, configId, description, createdAt)`. `language` is used for per-language stats, the default TTS/STT language and AI prompts.
- `DeckConfig(id, name, newPerDay=15, reviewsPerDay=200, desiredRetention=0.90, learningSteps=[1m,10m], relearningSteps=[10m], maxIntervalDays=36500, fuzz=true, burySiblings=true, leechThreshold=8, leechSuspend=false, newCardOrder added|random = added, mixSubDecks=true, fsrsParams?)`.
  - A deck config is a named **preset** that one or more decks use. `leechSuspend`, `newCardOrder` and `mixSubDecks` hold the per-preset options from §5.2. `mixSubDecks` came with database version 3 (2026-12-01), on for every existing preset.
  - **Two presets come with the app,** each with a starter deck of the same name:
    - "Français": 15 new cards per day, in the order they were added, so that frequent words come first.
    - "English": 5 new cards per day.
  - Every value of a preset, including the 15 and the 5, can be changed in the app (deck options, §5.4).
  - When "today" begins (`dayStartHour`, default 4:00) is **one app setting** (Settings → Studying, any full hour from 0:00 to 23:00), not part of a preset: daily limits, streaks and statistics are counted for the whole app. The app reads it in the background at startup, before the first screen counts cards; no code waits for a setting by blocking a thread.
- `NoteType(id, name, fields: List<FieldDef(name, dir ltr|rtl, kind text|image|audio)>, templates: List<CardTemplate(ord, name, front, back, enabled)>, css, kind standard|cloze, builtInKey?, builtInVersion)`. A disabled template creates no cards; this is how "Word → Meaning" is off by default (§5.1).
  - `kind` says how cards are made: one per enabled template, or one per cloze number. `builtInKey` marks a built-in type; the app can update a built-in type when a newer `builtInVersion` ships. Built-in types are read-only: I duplicate one to change it (§5.1).
- `Note(id, guid /* stable, random, unique */, noteTypeId, fieldsJson, tags, source manual|ai|import, createdAt, updatedAt)`
- `NoteVersion(id, noteId, fieldsJson, changedBy user|ai|import, at, aiModel?)`: history for undo. `aiModel` (from version 4) names the AI model when the text came from AI.
- `Card(id, noteId, ord, deckId, state new|learning|review|relearning, step, due, stability, difficulty, lastReview, reps, lapses, suspended, buriedUntil, flag)`
- `ReviewLog(id, cardId?, rating 1–4, reviewedAt, durationMs, stateBefore, stabilityAfter, difficultyAfter, scheduledDays)` The history stays when a card is deleted (`cardId` becomes empty), so statistics and the streak don't change afterwards.
- `Media(id, fileName, sha256, mime, width, height, origin camera|gallery|ai|import|tts|recording, aiModel?, aiPrompt?, createdAt)`
- `ChatThread(id, title, context note|general, noteId?, createdAt, updatedAt, summary?, summaryThroughId?)` and `ChatMessage(id, threadId, role user|model, text, feature, provider?, model?, providerData?, outcome complete|stopped|failed, usageId?, createdAt)`. Added in version 4 (Phase 3). A thread stays when its note is deleted (`noteId` becomes null). `providerData` is the provider's own record of an answer (Gemini: its steps, thinking included), sent back unchanged with the next question; token counts live in the answer's `UsageRecord`.
- `TutorSession(id, language, mode, provider, startedAt, endedAt, debriefJson?, metricsJson?)` and `TutorTurn(id, sessionId, speaker, text, audioFile?, startedAt, durationMs)`
- `ErrorEntry(id, language, original, corrected, explanation /* in the support language */, category gender|article|conjugation|tense|agreement|preposition|word-choice|word-order|pronunciation|style|other, severity, sessionId?, status pending|accepted|dismissed, noteId?, createdAt)`
- `AiSuggestion(id, kind newNote|editNote|tag|image|deckMove, payloadJson, reason, sourceType, sourceId, status pending|accepted|rejected|edited, createdAt, decidedAt)`
- `UsageRecord(id, provider, model, feature, tokensIn, tokensOut, tokensThinking, tokensCached, images, audioSeconds, estCostMicroUsd, paidTier, outcome, at)`. Added in version 4. `tokensOut` includes thinking; the cost is an estimate at the price of the call's date, in millionths of a dollar. It stays when its chat is deleted.
- Practice and exam tables (from Phase 5, §7.5 and §7.7). This is a sketch; it is finalized in that phase:
  - `Exercise(id, skill co|ce|ee|eo|en_speaking, format, source ai|imported|pasted, level, contentJson, mediaId?, createdAt)`
  - `ExerciseAttempt(id, exerciseId, mode practice|exam|mock, mockId?, startedAt, durationMs, answersJson, rawScore?, estLevel?, feedbackJson?)`
  - `MockExam(id, startedAt, endedAt, resultsJson)`
  - `SkillEstimate(id, skill, estLevel, basis practice|mock|official, at)`
  - `NclcBand(id, test co|ce|ee|eo, nclc, minScore, maxScore, sourceUrl, sourceDate)`: the editable IRCC table (§7.5), seeded from SPEC.
- `PromptOverride(name /* PK, e.g. "tutor_system" */, baseVersion, content, updatedAt)`, added in Phase 3 (§6.3), database version 4.
  - Deleting the row = "reset to default".
  - `baseVersion` lets the app warn when the default prompt in `assets/prompts/` is newer than my override.
- The user-editable tables above are app data, so they go into backups. Secrets never do.

---

## 5. Study core

### 5.1 Note types & templates
- Template syntax (Anki-compatible subset): `{{Field}}`, `{{FrontSide}}`, `{{#Field}}…{{/Field}}`, `{{^Field}}…{{/Field}}`, `{{cloze:Text}}` with `{{c1::answer::hint}}`, `{{tts fr_FR:Field}}` (play button using Android TTS; `{{tts:Field}}` reads in the language of the card's deck, and cloze marks are never read aloud), `{{type:Field}}` (optional), `[sound:file]`, `<img src="file">`.
- Rendering: sanitized HTML in a WebView. Local files only (WebViewAssetLoader); block all network requests. JavaScript is off, also for built-in templates: play buttons are `remember://` links that the app handles itself, and the answer is revealed by loading the back side.
- Built-in note types (I can duplicate them and edit templates/CSS in-app with a live preview):
  1. **Basic** (Front, Back) and **Basic + reverse**.
  2. **French Word (picture)**. Fields: Word (with article, e.g. "la pomme"), Gender (m/f/–), Meaning (English), MeaningFa (optional Persian meaning), Picture, Audio, Sentence, SentenceMeaning (English), IPA, Notes. Cards:
     - (a) *Picture → Word*: I say the word **with its article** aloud. The back shows the word colored by gender (blue = masculine, red = feminine; configurable), audio and sentence.
     - (b) *Audio → Meaning* (listening: audio autoplays, no text on the front).
     - (c) *Word → Meaning* (recognition; disabled by default).
     - There is one Picture field, for my own photo or any other picture (until 2026-12-01 there was a second field, "MyPhoto"; database version 2 moved its pictures into Picture, and a Picture it replaced stays in the note's history). Where each picture came from is recorded with the file (§5.5), which is what protects my own pictures from the AI (§6.6).
     - A note without any picture still gets card (a): the English meaning is the prompt (the Persian one only if there is no English one), and the back doesn't repeat it. This is how verb forms and other words without a picture are practised ("we have" → I say "nous avons"). A note without a recording still gets card (b): the phone reads the word aloud (TTS).
     - The Persian meaning, when filled, is shown small under the English one.
     - A card is only made when its front has something to show for that note.
  3. **Minimal Pair**. Fields: WordA, MeaningA, PictureA, AudioA, WordB, MeaningB, PictureB, AudioB, Note. Two cards: the front plays A (or B) and shows both options: their pictures if there are any, and always the two written words; I pick one; the back reveals the answer with its meaning. Trains pairs like rue/roue, vin/vent, tu/tout, ils sont/ils ont.
  4. **Phrase (production)**. Fields: Situation (in the support language), Phrase, Example, Audio, Notes. Card: Situation → I say the Phrase aloud. This is the main type for English speaking chunks.
  5. **Cloze**. Fields: Text, Meaning (English translation, shown with the question so it says which word is wanted), Extra, Audio. Without a recording the back reads the full sentence aloud (TTS).
  6. **Error Fix**. Fields: Intended (what I wanted to say, in the support language), Correct, MyAttempt, Explanation (English by default), Category. Card: Intended → I produce Correct. The back shows Correct with a read-aloud button, then MyAttempt (small, struck through) and the explanation.
- **Note type manager** (Home ⋮ → Note types): the list shows every type with the number of notes that use it. The types that come with the app are kept up to date by app updates and can't be changed; "Make a copy" gives me my own type, which opens in the editor.
  - The editor changes the name, the fields (add a text, picture or recording field; rename; move; text direction; remove), the card layouts (name, question side, answer side, whether it makes cards; add or remove a layout) and the style (CSS). A preview of the chosen layout follows what I type, with my newest note of that type or with sample text, and names template mistakes such as an unknown field.
  - Nothing is lost by a change: renaming a field renames it in every note, in their history and in the layouts; a field can be removed only when no note has content in it; a layout that has cards can't be removed or turned off; a layout that is new or newly turned on gets its cards for the notes that already exist. The editor says what stands in the way of saving.
  - My own type can be deleted only while no note uses it.
  - A copy of French Word keeps the gender choice (a type with the text fields "Word" and "Gender"); my own types show their field names as labels.
- Every new note gets a stable random `guid`, never derived from field contents.

### 5.2 Scheduler (`:srs`)
- FSRS-6, ported from **py-fsrs** (MIT). Keep its license in `THIRD_PARTY_NOTICES.md`.
- Ratings Again/Hard/Good/Easy, learning and relearning steps, desired retention per deck config, maximum interval, fuzzing, default parameters from py-fsrs.
- **Parity tests:** generate golden test vectors with py-fsrs (`pip install fsrs` on my computer), commit them as JSON, and assert that the Kotlin port matches them (intervals, stability, difficulty within a small tolerance) for many random review sequences.
- Queue: learning cards due now → reviews due → new cards (daily limit; added order or random, per config). Bury siblings. Leech detection (tag "leech", optional suspend).
  - A **study day** starts at `dayStartHour` (4:00) in my time zone, not at midnight.
  - A review card is due on a day, not at a minute: every review card due before the study day ends can be studied from the start of that day.
  - A learning card that is not due yet never comes before a review or a new card that still waits.
  - **Learn ahead** (Settings → Studying; 0, 5, 10 or 20 minutes; **0 by default**, changed 2026-12-05): when only learning cards are left, the next one may come that much before it is due. Until it may come, the study screen says "Next card in mm:ss", counts down every second, and shows the card by itself when its time comes. I can leave the screen and come back later: the countdown runs only while the screen is visible (nothing plays while I'm away), and a card that became due in the meantime is shown at once.
  - The new-card limit and the review limit are counted separately. Learning cards are never limited.
  - Studying a deck with sub-decks uses the options of that deck: its daily limits count the whole deck with its sub-decks.
  - **Mix new cards from sub-decks** (`mixSubDecks`, on by default; added 2026-12-01): when a deck with sub-decks is studied, its new cards take turns between its direct sub-decks (each with everything below it; cards in the deck itself are one more group, listed first). The next new card always comes from the group that has introduced the fewest new cards today, wherever they were studied; on a tie, from the one listed first in the deck list. So "Français" with "Grammaire" and "Vocabulaire" gives grammar, vocabulary, grammar, … within its 15 new cards a day, also when I study in several sessions or study a sub-deck alone first. Inside a group the new-card order (added or random) applies, so later lessons inside "Grammaire" still come one after the other. Studying a sub-deck alone follows that sub-deck's own options. Reviews and learning cards don't take turns. Off: new cards come in the new-card order across the whole deck.
  - Bury siblings: a note shows at most one of its new or review cards per day. Answering a card hides those siblings until the next study day. Cards in learning steps are not hidden.
  - Leech: a card becomes a leech at its 8th lapse (`leechThreshold`), and is reported again after every 4 more.
  - The interval on a rating button is exactly the one that is applied, including fuzz.
- Undo last answer. Show the next interval on each rating button.
- Later (Phase 8): parameter optimization. Export ReviewLog, run the py-fsrs Optimizer on my computer, import the parameters.

### 5.3 Review screen
- Front → tap "Show answer" → back + 4 rating buttons with intervals.
- Toolbar: undo, edit note, flag, suspend, bury, **Ask AI** (§6.4), **Speak** (§7.2).
- **Record and compare** (on the answer side of a card with audio, above the rating buttons): "Record & compare" records me saying the answer; when I tap "Stop", the model audio plays and then my recording. "Replay both" plays the two again, "Record again" replaces my attempt. Offline, no speech recognition, no score: I compare by ear.
  - Only my latest attempt per card is kept, as a temporary file in the app's cache. It is deleted when the study session ends, and it is never part of a note, of the media folder or of a backup. An attempt stops by itself after one minute.
  - The microphone permission is asked the first time (§5.5).
- Audio autoplay (Settings → Studying, on by default): a card's audio starts by itself when the card or its answer appears. When it is off, cards stay silent until I tap ▶ or 🐢. Session progress (due/new left). Daily goal and streak.
- **Deck introduction:** a deck's description is shown like a card (same renderer, sanitized HTML) on its own screen before studying, with a "Start studying" button. Two marks make play buttons: `[tts fr_FR:nous avons]` (read aloud) and `[sound:file.mp3]`. Lesson decks (§5.7) explain their topic there. A deck without a description starts studying at once.
- If the phone has no voice for the deck's language, the introduction and the review screen say so and offer a button to the phone's voice settings (§5.5).

### 5.4 Browse & edit
- Search by text, deck, tag, state, flag, "added today", "has no picture". Sorting. Multi-select bulk actions: move, tag, suspend, delete (with confirmation), generate images (§6.7), generate TTS audio, send to AI for improvement (→ Inbox).
  - Browse lists **notes**, one line each: the first text (a gap sentence with its gaps in [brackets]), the meaning, the deck, when the next card is due (or "New", "Set aside"), and the flag. Tapping a note opens it in the note editor; a long press starts selecting. It opens from the search button on Home (all notes) or from a deck's menu (that deck with its sub-decks).
  - The search finds notes that contain every word typed, ignoring accents ("etre" finds "être"), case, the kind of apostrophe, and Persian written with Arabic letters or without the zero-width non-joiner. Deck, state and flag must hold for the same card. "Added today" uses the study day (§5.2). "No picture" lists notes whose type has a picture field and that have no picture yet.
  - Orders: newest first (default), oldest first, A to Z, due first, recently changed. The chosen order is remembered.
  - Selected notes can be moved to another deck, get or lose tags, be set aside (suspended) or brought back, and get a flag; every card of each note changes. Deleting asks first and says how many cards go with the notes; past answers stay in the statistics. Until backups exist (Phase 2), a deletion can be undone for as long as its message is shown (it stays until closed).
  - Flags: four colours (red, orange, green, blue), set in Browse or from the review screen's menu.
- Deleting a deck: **until backups exist (Phase 2) only a deck without cards can be deleted**; a deck with cards (its own or in sub-decks) says how many it holds and that they must be moved or deleted first. After Phase 2, delete-with-confirmation comes back (the confirmation states what goes with the deck).
- Deck options: choose the preset when creating a deck, and edit its values later (new cards per day, reviews per day, order of new cards, steps, desired retention, …). If several decks share the preset, the screen says so.
- Note editor: fields by type, each in its own text direction; image from camera / gallery / AI / remove; audio by recording / TTS / remove; card preview; version history with restore.
  - Opened with "Add note" from a deck's menu (that deck preselected; a French deck starts with the French Word type) and with "Edit note" from the review screen, which shows the edited card right away.
  - A gap sentence's text has a […] button: the selected words become the next gap (`{{cN::…}}`).
  - The fields of the built-in note types have friendly labels in the app's language ("Meaning (Persian, optional)" for `MeaningFa`); the names in the data and in templates stay as they are. My own note types show their field names.
  - The gender of a French word is a choice of masculine, feminine or none (stored as m, f or nothing). The editor fills it in from the article of the word: le or un → masculine, la or une → feminine, as soon as a noun follows. After l' or les (and for words without an article) I choose. A choice I made myself stays until the article changes.
  - A note that makes no card can't be saved; the editor says what is missing. After adding, the form stays open with the same type, deck and tags, ready for the next note.
  - Restoring from the history loads the older version into the editor; saving it adds a new version, so nothing in the history is lost.

### 5.5 Media
- Images stored as WebP, longest side ≤ 1024 px (configurable), deduplicated by sha256, in app-private `media/`.
  - Sources: the camera (the phone's camera app writes the photo into a file of the app, so the app needs no camera permission and the photo doesn't go into the gallery), the gallery (Android's photo picker: the app sees only the picture I pick) and the clipboard ("Paste", for a picture copied in a browser with "Copy image").
  - Every picture is turned upright (its EXIF orientation is applied) and re-encoded from its pixels, so **nothing else of the original file is kept**: no EXIF, so no GPS position, camera model or date, and no XMP. Backups go to Google Drive (§9.1).
- Recordings: AAC, mono, 44.1 kHz, in an `.m4a` file, at most 2 minutes. The microphone permission is asked the first time I tap "Record"; if I refuse, the editor says how to allow it in the app's settings. ▶ plays a recording at its own speed, 🐢 at 0.6×.
- Removing or replacing a picture or recording only empties the field: the file stays, because older versions of the note (§5.4) may still use it. The note's history shows older pictures as small pictures, so a replaced one can be found and brought back.
- Every file remembers where it came from: camera, gallery, clipboard, recording, AI, import, TTS. If I add a picture that the AI had made before, it counts as mine from then on.
- Unused-media cleanup tool (with confirmation): Settings → Pictures and recordings shows how many files there are and how many nothing uses, and removes those. A file counts as used if a note, an older version of a note, a deck introduction or a note type refers to it; files starting with "_" (note-type files, Anki's convention) are always kept.
- TTS uses the engines installed on the phone. For each language the app takes the first engine that has an installed voice (the phone's default engine first), so French works as soon as any engine has a French voice.
- **Voices** (Settings → Voices): one voice per language. French: **French (France), the default**, or French (Canada). English: English (United States), the default, or English (United Kingdom). Each has a ▶ button that reads a sample in that voice.
  - A voice counts as installed only if an engine has a voice of that very country that is on the phone and works without the internet. French from France is not shown as Canadian French.
  - A phone can have several speech engines (for example Samsung's and Google's). Under a voice that is not downloaded yet, Settings names the engine that offers it, because it must be installed there. An engine that returns an empty voice list is asked again a few times before the app concludes that it never lists voices.
  - Until the chosen voice is installed, the language's default voice reads, and Settings says so. If any voice is missing, Settings shows the steps to install one, with a button that opens the phone's text-to-speech settings (`com.android.settings.TTS_SETTINGS`, else `TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA`).
  - The choice applies wherever a card, a lesson introduction or a sample asks for the language's default voice (`fr_FR`, `en_US`). A template that names another voice itself (for example `fr_CA`) keeps it.
  - An engine with a voice of the wanted country is preferred over one that only has another country's voice.
- **Speech speed** (Settings → Speech speed): one value for French and one for English, a slider from 0.5× to 1.5× in steps of 0.1×, defaults **0.85× for French** and **1.0× for English**, each with a "Play sample" button. Any other language is read at 1.0×. It applies to everything the app reads aloud: cards, lesson introductions, and later the tutor.
  - The app always sets the speed and a normal pitch itself. The phone's own text-to-speech speed and pitch are never used (on my phone they were 3.05× and 2.12×, which made the first lesson far too fast).
- **Slow replay:** next to every ▶ there is a 🐢 button that reads at 0.6× (or at the normal speed, if that is even slower). The review screen also has one in its top bar, next to "Play the audio again". Recorded audio files get the same button with task 1.11.

### 5.6 Stats (simple v1)
Reviews per day, true retention (last 30 days), due forecast (next 14 days), streak, study time, cards by state. Per language and deck.
- **Daily goal** (Settings → Daily goal). By default: **finish today's cards**, that is all due reviews and today's new cards (not a number picked out of the air). It is met when I answered at least one card today, every review due today at least once, and every one of today's new cards at least once, in all decks. Cards still in their short learning steps (minutes, for example after "Hard" or "Again") come back later that day but don't hold back the goal or the streak (changed 2026-12-05). "Cards left today" counts exactly those new cards and reviews. The other choice is a **time goal**: a number of minutes a day (5 to 180, in steps of 5; 20 by default).
  - A day on which the goal was met is remembered as a goal day, by the goal that was set on that day. It stays a goal day if cards are added later that day or the goal is changed later.
- **Streak:** goal days in a row. A day that is still running never breaks it. **One rest day a week** (a setting, on by default): one missed day in any seven doesn't break the streak, as long as the day before it was a goal day.
- Home shows the streak and where I stand today ("23 cards left today", "Today's goal is met"); tapping it opens the statistics (also in the ⋮ menu).
- **The statistics screen**, for all decks or one language:
  - today: goal, cards answered, minutes studied, streak;
  - **minutes studied per day**, last 14 days (a bar per day; tapping a day shows its minutes and cards), and the **average seconds per card** over the last 30 days;
  - **workload forecast for the next 14 days** in minutes: the reviews that are scheduled, the new cards of each day (while the deck has any), the extra showings of a new card on its first day, and the first reviews of the cards that will be learned (the scheduler is asked when a card answered "Good" comes back, with the deck's own settings), all at my own pace (10 s per card until I have answered 20 cards). If a day goes **over 30 minutes** and new cards are part of the forecast, a hint says to lower "New cards per day" in the deck's study options;
  - **true retention, last 30 days**, for all decks and **per deck** (a deck counts with its sub-decks): of the answers to cards I had learned before (state "review"), how many were not "Again";
  - cards by state: new, learning, review, set aside.
- A study day starts at 4:00 (§5.2), also here.

### 5.7 Built-in lessons
- A lesson that comes with the app is a deck with an introduction (§5.3) and ready-made notes. It is added to my decks once, at app start; a lesson I change or delete is never brought back or overwritten. Its notes carry fixed guids and the tag `lesson-<key>`, so they are never added twice and can be found again (for example to move them into the real app by export and import, Phase 2).
- All lesson text is in the support language (§2). French content is checked by hand (spelling, accents, IPA, liaison) before it ships; audio is TTS (fr-FR).
- First lesson: **"Français::Grammaire::01 être & avoir (présent)"**.
  - Introduction: what the two verbs mean, both conjugation tables (je/j', tu, il, elle, on, nous, vous, ils, elles) with IPA, English meaning and a play button per form, and seven points: elision (j'ai); liaison (nous‿avons, vous‿avez, vous‿êtes, ils‿ont, elles‿ont, on‿a, on‿est; ‿ is never written; pronoun + verb liaison is always made); enchaînement (il est [i.lɛ], elle a [ɛ.la]); ils sont /s/ vs ils‿ont /z/; the /y/ of *tu* vs the /u/ of *tout*; *on* = "we" in everyday speech; avoir where English says "to be" (age, physical states and some feelings: faim, soif, froid, chaud, peur), with a warning against *je suis chaud / froid*.
  - 18 forms as French Word notes: a production card (English cue → I say the French) and a listening card (audio → meaning) each.
  - 18 gap sentences (Cloze) with English translations and audio, so that every form appears in a sentence; notes on the missing article before a job, and on the liaisons in *deux‿enfants* and *elles‿ont vingt‿ans*. 2 Minimal Pair notes (ils sont / ils ont, elles sont / elles ont) without pictures.
  - New cards come in lesson order: être, its sentences, avoir, its sentences. For each form the **listening card comes first** and the production card a day later (one card per note a day), so I hear a form before I have to say it. Each sont/ont pair comes right after the second of its two forms (ils ont, elles ont).
- Second lesson: **"Français::Vocabulaire::01 La maison et la vie quotidienne"** (added at the end of Phase 1, so that there are 30 cards with pictures to study).
  - 30 very common concrete nouns: at home, food and drink, the family, everyday objects. Each is a French Word note: the noun with its article (le, la, l'), its gender, the English meaning, the IPA of article and noun together, a short A1 sentence with its translation (with *être* or *avoir* from lesson 01 where that is natural), a note, and a picture. Audio is TTS.
  - Introduction: always learn a noun with its article; le, la, l', les and un, une, des with play buttons; l' hides the gender; the silent plural -s; liaison after les, des and un (*un* with /ɛ̃/ mostly in France; Quebec French usually keeps /œ̃/); a final -e is no reliable sign; and five endings that are reliable, with their main exceptions (-tion/-sion, -ette, -ment, -age, -eau).
  - Two cards per noun: the **listening card first** (audio → meaning), the picture card a day later (picture → I say the word with its article).
- Third lesson: **"Français::Grammaire::02 Les verbes en -er + ne … pas"** (2026-12-08, the first of the lessons for studying on my own).
  - Introduction: the endings (-e, -es, -e, -ons, -ez, -ent) with the tables of *parler* and *aimer* (IPA, meaning, play buttons), and six points: three silent endings (seven of nine forms sound alike; -ent of a verb is never pronounced); *il parle* and *ils parlent* sound the same, the liaison tells *il aime* from *ils‿aiment*; elision and liaison as with *avoir* (the /z/ after *nous*, *vous*, *ils* and *elles* only before a vowel or a silent h); the spelling of *nous mangeons* and *nous commençons* (and that verbs like *acheter* come later); one present for "I work", "I'm working" and, with *depuis*, "I've been working"; *aimer* = like or love, *aimer bien*. Then *ne … pas*: n' before a vowel, with *être* and *avoir*, *un/une/des* → *de* after a negative verb (not *le/la/les*, nothing after *être*), and the *ne* left out in everyday speech.
  - The 9 forms of *aimer* as French Word notes (every form sounds different), 10 common -er verbs with an example sentence each, 17 gap sentences (11 in the present, 6 negative), and 2 Minimal Pair notes that tell the singular from the plural by the liaison (*il aime / ils aiment*, *elle habite / elles habitent*). Canadian contexts where natural (Montréal, Toronto, Québec, hockey, *l'autobus*, the 24-hour clock, prices in dollars).
  - The order: the forms of *aimer* (listening first, as in lesson 01) with the first pair after *ils aiment*, the verbs with the second pair after *habiter*, then the sentences, the negative ones last.
  - A hyphen that starts an ending (-ent) is a non-breaking one, so an ending never breaks at the end of a line; a long example sentence in the introduction may wrap between words, with its last word kept next to its play buttons.
- Fourth lesson: **"Français::Vocabulaire::02 Nombres, heure, jours et prix"** (2026-12-08).
  - Introduction: the tables of 0–20 and of the tens, 100 and 1000 (IPA, digits, play buttons); how the other numbers are built (*et* in 21–61 and 71, 70–79 from 60, 80 = 4 × 20 and 90 = 80 + 10, *septante*/*nonante* not used in Canada, *cents* and *quatre-vingts* lose their s before another number, *mille* never takes one, a space between thousands and a decimal comma); *six*, *dix* and *neuf* changing their sound. The time: *Quelle heure est-il ?*, the 24-hour clock written 14 h 30, the 12-hour clock in conversation (*et quart*, *et demie*, *moins le quart*, in Quebec often *moins quart*), *heure* is feminine, *midi*, *minuit*. The days (masculine, no capital, *lundi* vs *le lundi*, *la fin de semaine* in Quebec). Prices: 4,99 $ said in words, *C'est combien ?*, *Ça fait …* at the checkout (*à la caisse*), taxes added there.
  - 26 numbers (1–16, the tens, 100, 1000) as French Word notes whose meaning is the number in digits, so the "Say it" card shows the digits; the 7 days with a sentence each; 15 gap sentences (times, prices, ages, an area code, today's day); 2 Minimal Pair notes (*deux / douze*, *treize / seize*). 50 notes, 85 cards; no pictures.
  - The order: the numbers (listening first) with each pair right after its second number, then the days, then the sentences.
- Fifth lesson: **"Français::Grammaire::03 Poser des questions"** (2026-12-08).
  - Introduction: three ways to ask a yes/no question (the voice going up, *est-ce que*, inversion to recognize; the app's voice may hardly rise, so the text says to listen for it in real speech); *oui*, *non* and *si*; the table of question words; where the question word goes (first with *est-ce que*, or at the end in everyday speech, *que* → *quoi*); *quel* agreeing with its noun; *pourquoi* … *parce que*; being polite with *vous* (in Quebec people switch to *tu* quickly, even at work: start with *vous* and follow the other person), *Excusez-moi*, *s'il vous plaît*.
  - 10 question words as French Word notes with a question each (*qui, quoi, où, quand, comment, combien, pourquoi, quel, est-ce que, qu'est-ce que*); 18 gap sentences (yes/no, the word first, the word at the end, *quel/quelle*); 1 Minimal Pair note (*est-ce que / qu'est-ce que*); 10 Phrase notes, the first in a lesson: a situation in English, and I ask the question in French aloud (repeat, more slowly, I don't understand, English, the metro, a bank nearby, closing time, the price, what this is, and one with *tu*). The back of these cards also shows the other correct answers, marked "formal" or "everyday" where that matters (for *Est-ce que vous parlez anglais ?*: *Vous parlez anglais ?* or *Parlez-vous anglais ?*), so that a correct variant doesn't feel wrong. 39 notes, 50 cards.
  - The order: the words (listening first) with the pair after *qu'est-ce que*, the gap sentences, then the questions to say.
- Sixth lesson: **"Français::Grammaire::04 aller, faire, venir, prendre"** (2026-12-08).
  - Introduction: the tables of the four verbs (six forms each; *elle* and *on* like *il*, *elles* like *ils*); *aller à* with *au* and *aux*; *faire* for activities and the weather (*nous faisons* /fə.zɔ̃/, *vous faites*); *venir de* for where someone comes from (*du Mexique*, *de France*; the card adds *d'* before a vowel, *d'Italie*); *prendre* for transport and for food and drinks; the plural /n/ of *ils viennent* and *ils prennent*, and *ils vont* vs *ils font*. Then the near future: *aller* + an infinitive, *ne … pas* around *aller*, and time words (*demain*, *ce soir*, *la semaine prochaine*, *en fin de semaine*).
  - 24 forms as French Word notes, 18 gap sentences (13 in the present, the last 5 in the near future), 3 Minimal Pair notes (*ils vont / ils font*, *il vient / ils viennent*, *il prend / ils prennent*). 45 notes, 72 cards. Canadian contexts: the bus to work, *l'épicerie* and *faire l'épicerie*, Quebec City on the weekend, the cold, skiing at Mont-Tremblant, the metro, snow tomorrow.
  - The order: *aller*, *faire* with the *vont/font* pair, *venir* with its pair, *prendre* with its pair, then the sentences, the near future last.
- **French that is read aloud never contains digits**, in any lesson: a speech engine reads "4,99 $" as "quatre virgule quatre-vingt-dix-neuf", so times, prices and numbers in French sentences are written in words, with the digits in the English meaning or the notes. A test checks every card and every introduction.
- **Pictures that come with a lesson** are files in the app's assets (`assets/lessons/<key>/`). When the lesson is added they are copied unchanged into my media folder, with the origin "import", and the note's picture field gets the file name. A picture never changes under the same path. I can replace any of them with my own photo; that is an edit like any other, so a later version of the lesson never brings its own picture back. Their source and license are in `THIRD_PARTY_NOTICES.md`.
- A lesson has a version. A newer version (coming with an app update):
  - adds the notes that are new in it, never ones I deleted (if I deleted the whole lesson, it stays deleted);
  - updates the notes I haven't edited myself; their old content stays in the note's history;
  - replaces the introduction only while it is still the one the app wrote;
  - puts the cards I haven't studied yet in the lesson's order.
  It never deletes anything, and studied cards keep their schedule.
- French text in lessons has a non-breaking space before ? and !, so they never wrap onto a new line.
- The full content of every lesson is exported to `docs/lessons/` (a test keeps it in step), so a second reviewer can check the French.
- Later lessons follow the same shape. AI-written lessons (Phase 3+) go through the AI Inbox like any other AI content (§6.6).
- **Next lessons (the owner's OK, 2026-12-08), in the order that leads toward TEF Canada:** Grammaire 02 "Les verbes en -er + ne … pas" (done, the third lesson above; most French verbs, and negation: most simple sentences); Vocabulaire 02 "Les nombres, l'heure, les jours et les prix" (done, the fourth lesson above; TEF listening is full of numbers, times, dates and prices; 70–99 are hard to hear; speaking Section A asks prices and opening hours); Grammaire 03 "Poser des questions" (done, the fifth lesson above; speaking Section A is asking for information); then, if time allows, Grammaire 04 "aller, faire, venir, prendre + le futur proche" (done, the sixth lesson above). Later: the town, services and transport; partitive articles and quantities; the passé composé (writing Section A); adjectives; object pronouns.
  - Where it is natural, the contexts are Canadian, as in TEF Canada: prices like 4,99 $, times like 14 h 30, Canadian places and services.
  - Each lesson is written to `docs/lessons/` and checked by the owner's reviewer before it reaches the real app.

---

## 6. AI features

### 6.1 Providers & settings
- Providers: **Claude** (Anthropic Messages API) and **Gemini** (the Gemini Interactions API, Google's recommended interface since June 2026; `generateContent` is legacy; prefer stable APIs over beta ones). Docs in §12.
- **For now Gemini is the only provider (my decision, 2026-12-07).** The provider layer is built so Claude can be added later; until then every feature uses Gemini, and the Claude client and its settings wait.
- Settings → AI: API key per provider (masked, with "Test connection"), model and thinking level per feature, provider per feature, monthly budget, editable price table (used only for estimates; each price with the dates it applies, because providers change prices on a set date).
- Gemini keys have a free tier (Google may use prompts and answers to improve its products, and people may read them) and a paid tier (a Cloud billing account). The API doesn't say which, so Settings shows the free-tier notice once and lets me mark my key as paid. Reaching the free daily limit is said clearly, with when it resets.
- **A second model (my decision, 2026-12-07):** Settings → AI has a second Gemini model, empty by default since 2026-12-08 (see the default models below). When the first model says it is busy (503, overloaded, or its per-minute limit) or its answer hasn't started about 30 s after the question, the same question goes once to the second model, without waiting for retries of the first. While it switches, the chat says so; every answer shows the model that wrote it, and its cost is recorded at that model's price. An empty field means no second model (the first model is retried and waited for, as before). "Test connection" tries both models. **When the first model's daily limit is used up** (my decision, 2026-12-08), the question goes to the second model, the chat says until when, and later questions go straight to the second model until the limit starts again at midnight Pacific time, instead of asking the first one again. The app remembers this on the phone only (not in backups); "Test connection" still asks the first model, and its answer ends the wait early (for example after the key moved to the paid tier).
- Default models at time of writing (Nov 2026). **Verify them in the docs and keep them configurable:**
  - Claude: chat and tutor `claude-sonnet-5-5`; quick/cheap tasks (live corrections, JSON extraction) `claude-haiku-5-5`; optional deep analysis `claude-opus-5-5`.
  - Gemini: `gemini-3.5-flash-lite` for Ask AI (thinking low) and for "Is my sentence correct?" (thinking medium), with no second model (my decision, 2026-12-08, after the comparison of task 3.16: on the free tier it was the only one of the three models compared that answered reliably, and its answers were as good; `gemini-3.8-flash` and `gemini-4-hydrogen` were refused nearly every time, and 3.8 Flash's answers that came started after more than 30 s). Transcription: the current Flash text model. Images: the cheapest current "Nano Banana" image model (e.g. `gemini-3.1-flash-lite-image`). Realtime voice (Phase 8): the current native-audio Live model.
- At time of writing the Claude API doesn't accept audio input (verify). Voice with Claude always goes STT → text → Claude → TTS.
- Default provider per feature: Ask AI, Tutor, Debrief/error extraction and Card generation → Claude. Images, transcription of long recordings (optional) and realtime voice → Gemini.

### 6.2 Reliability & cost
- Timeouts, retries with backoff on 429/5xx, clear error messages in the app's language, a cancel button.
- On failure, offer to retry with the other provider.
- Structured outputs: request JSON that follows a schema (Claude: tool use / structured outputs, per current docs; Gemini: response schema). Validate it; retry once on invalid JSON; never apply invalid data.
- A UsageRecord for every call (token counts from the API response). Budget: warn at 80 %, block at 100 % (override with confirmation). Bulk operations show the item count and estimated cost before running.
  - The budget counts the calls made with a key marked as paid, per month in Pacific time like Google's billing; on the free tier nothing is charged, so nothing is blocked. A budget of 0 means none. From 80 % the chat says how much is used; at 100 % a question isn't sent, and "Ask anyway" sends it after a confirmation.
  - Settings → AI shows this month's use in one line; its Usage screen shows the calls (and how many got no answer), tokens and estimated cost by feature and by model, each call priced with the price table at its own day, and names any model the table has no price for.

### 6.3 Prompt templates
- Stored as files in `assets/prompts/` (e.g. `tutor_system.md`, `debrief.md`, `card_generation.md`, `ask_ai.md`, `image_prompt.md`), with variables like `{{learner_profile}}`, `{{language}}`, `{{level}}`, `{{recurring_errors}}`, `{{card_fields}}`.
- Settings → Advanced → Prompts: view, edit, reset to default (my overrides are saved in the DB). Each template has a version number.
- All prompts follow the pedagogy rules in §8.

- Every prompt gets the learner profile (§2), including the **support language** (English) and whether Persian explanations are wanted. No prompt hardcodes a language for explanations.

### 6.4 Ask AI (chat)
- From any card (context = note fields + deck + profile) or as a general chat. Provider switch in the chat header. Streaming. Markdown rendering, with RTL/LTR handled per paragraph.
- Quick actions: "Explain this", "More examples", "Compare with English" (and with Persian when "Also explain in Persian" is on), "Make a memory hook", "Is my sentence correct?".
- "Save to card" appends the selected answer to the note's Notes field and never replaces what is there (through the Inbox if that setting is on, from Phase 4). The note's history records that the text came from AI, with the model and the time; it can be undone.
- "Is my sentence correct?" first says where the problem is and what kind it is, with a hint, so I can try to fix it myself; "Show answer" gives the corrected sentence and a short explanation.
- Threads are saved; long threads are summarized to stay within the context window.

### 6.5 Card generation
- Sources: pasted text, a photo of a textbook page (vision), a word list, a chat answer, a tutor debrief, the Error Log, unknown words from TEF practice (§7.5).
- The AI returns notes for a chosen note type: French nouns always with article and gender, English meaning (plus a Persian meaning when "Also explain in Persian" is on), one example sentence with its English translation at my level, optional IPA, uncertain items flagged.
- Dedupe against existing notes (normalized word/phrase per note type). Results go to the Inbox.

### 6.6 AI Inbox (human in the loop)
- Pending suggestions grouped by source, each with a preview/diff. Actions: accept, edit then accept, reject; bulk accept/reject.
- Settings: auto-accept per kind (off by default for every kind).
- Accepted edits create NoteVersion entries (undoable). The AI can never delete.
- **My own pictures and recordings:** the AI never replaces or removes a picture or recording that I added myself (camera, gallery, paste, my own recording, an import; in short, any file the AI didn't make). A suggestion that would do so always waits in the Inbox and says so; it is applied only after I approve that replacement, also when auto-accept is on for its kind. The rest of such a suggestion (text fields) follows the normal rules. Files the AI made, and empty fields, are the AI's to fill or replace.

### 6.7 AI images (Gemini)
- Per note ("Generate image") or in bulk for selected notes (with cost confirmation). Runs as a WorkManager queue with progress and retry.
- The prompt is built from Word + Meaning + an optional memory hook + a style preset ("simple flat illustration", "photo-realistic", "cartoon", custom). Rules: one clear subject, plain background, the same style across a deck, **no text, letters or numbers in the image**, culturally neutral, family-friendly.
- For abstract words, tell me that pictures work best for concrete words, and suggest a memory-hook scene or an example sentence instead.
- Keep up to 3 alternatives per note; I choose one. Store the model and prompt in Media.

---

## 7. Voice & speaking practice

### 7.1 Voice tutor (v1 pipeline, works with Claude or Gemini)
- Mic button (push-to-talk, or tap to start with end-of-speech detection) → Android SpeechRecognizer (fr-FR / en-US / en-GB, on-device preferred) with partial results → the transcript is shown and I can edit it before sending → LLM reply (streamed) → TTS speaks it. Fallback: type instead of speaking.
- Optionally save my audio for each turn (setting, default on) for playback and metrics.
- Modes: Free talk (topics from my interests) · Role-plays (café, renting an apartment, doctor, phone call, job interview, work meeting) · TEF EO Sections A and B (§7.5.3) · English interview/meeting · English test speaking (optional, §7.7) · 4/3/2 drill (§7.3) · Shadowing (§7.3).
- **Live corrections panel** (default on, silent): after each of my turns, a cheap model checks that turn and shows up to 2 corrections in a collapsible panel. The tutor does not interrupt the conversation by voice (setting "Interrupt to correct": off / gentle / always; default off).
- "Gentle" mode: once per major error, the tutor asks me to try again before giving the correct form.
- End of session → **Debrief** (structured JSON):
  - errors {original, corrected, explanation, category, severity}; the explanation is in the support language (§2)
  - more natural phrasings {mine, better}
  - vocabulary gaps (words I said in English or Persian instead, or avoided)
  - 3 strengths and 3 focus points for next time
  - estimated level indicators, always labelled "estimate"
- Debrief → ErrorEntry (pending) → I review → accepted items become suggested cards (Error Fix / Phrase / Cloze / French Word) in the Inbox, with one-tap "accept all".
- Accepted errors update the recurring-errors summary in my profile, which is fed into future prompts.
- **Known limitation (show it in Help):** speech recognition tends to output the most likely *correct* sentence, so some grammar and pronunciation mistakes never appear in the transcript. Pronunciation scoring is not reliable; use a human tutor for that.

### 7.2 Speak-the-answer (review)
- On production cards (Picture → Word, Phrase, Error Fix): tap the mic → STT → compare with the expected answer (normalize case, punctuation and apostrophes; accents strict or lenient per setting) → show a match or the differences. Advisory only; I still choose the rating.

### 7.3 Fluency drills
- **4/3/2:** pick a topic → speak for 4 min, then 3 min, then 2 min on the same topic (timers and beeps). Each round is recorded. Long recordings are transcribed after recording (a provider that accepts audio, e.g. Gemini, or chunked on-device STT).
- Approximate metrics per round: words per minute, pauses > 0.5 s (energy-based detection), mean length of run, self-corrections (from the transcript). Chart over weeks. Monthly benchmark: same topic, 2 minutes.
- **Shadowing:** sentence list (from my cards, or generated at my level) → play TTS/native audio → I repeat → transcript compared → next sentence. Speed control.

### 7.4 Pronunciation help (light)
- Minimal Pair cards (§5.1) and shadowing (§7.3). No automatic pronunciation score in v1.

### 7.5 TEF Canada practice (unofficial)
Default goal: NCLC 7+ in every skill, with the practice target from §2. The practice copies the real exam format. **Every score is an "unofficial estimate"**, and the app labels it that way everywhere.

**Rules for exam facts**
- Never invent official rules.
- Every format or score fact shown in the app carries its source link and a "checked on" date.
- **Before implementing each part, re-check the official site** (Le français des affaires: lefrancaisdesaffaires.fr; IRCC: canada.ca).
- Exam: TEF Canada only. TEF IRN is out of scope.

**Reference: current exam format.** Official site, checked 2026-11-25. The latest format change found took effect on 11 Dec 2023: fewer CO/CE questions, same durations.

| Test | Format | Time |
|---|---|---|
| CO: listening (compréhension de l'oral) | 40 MCQ, 4 options, one correct. **Each audio plays only once**; it starts automatically after a few seconds to read the questions. Answer as you go; **no going back**. | 40 min |
| CE: reading (compréhension de l'écrit) | 40 MCQ, 4 options, one correct. Free navigation between questions. | 60 min |
| EE: writing (expression écrite) | Section A, 25 min: continue an article (≥ 80 words). Section B, 35 min: express and justify a point of view (≥ 200 words). Typed on a computer (virtual keyboard for accents). | 60 min |
| EO: speaking (expression orale) | Face to face with an examiner, recorded. Section A, 5 min: obtain information. Section B, 10 min: present arguments to convince. | 15 min |

- All four tests are taken on the same day.
- No notes or scrap paper are allowed in CO, CE or EO.
- CO/CE are marked automatically. EE/EO are each assessed by two assessors.
- Results give a score per test (0–699), a CEFR level and an NCLC level.
- **Validity:**
  - The TEF site: 2 years from the certificate's issue date.
  - IRCC: results must be less than 2 years old when the Express Entry profile is created and when the PR application is submitted. Its FSW page counts the 2 years from the **test date**.
  - The app uses the stricter rule, the test date, for any expiry date.

**IRCC NCLC table** for TEF Canada, from the Express Entry language-testing page (page date 2026-10-16), "Équivalence ancien score" column. The app keeps it as an editable reference table, with its source and date. It is used to convert my **real** results; practice estimates don't produce TEF scores.

| NCLC | EO (speaking) | CO (listening) | CE (reading) | EE (writing) |
|---|---|---|---|---|
| 10 | 393–450 | 316–360 | 263–300 | 393–450 |
| 9 | 371–392 | 298–315 | 248–262 | 371–392 |
| 8 | 349–370 | 280–297 | 233–247 | 349–370 |
| **7** | **310–348** | **249–279** | **207–232** | **310–348** |
| 6 | 271–309 | 217–248 | 181–206 | 271–309 |
| 5 | 226–270 | 181–216 | 151–180 | 226–270 |
| 4 | 181–225 | 145–180 | 121–150 | 181–225 |

#### 7.5.1 Listening (CO)
- **Exam mode:** like the real test.
  - Official: each audio plays **once**, with no replay. Its questions show for a few seconds before the audio starts automatically, and they stay visible.
  - Official: I answer the 4-option MCQs as I go, with no going back. A timer runs.
  - App rule (not stated officially): the audio can't be paused in exam mode.
- **Practice mode:**
  - Replay is allowed.
  - After I answer, I see the transcript and a short explanation in the support language (English).
  - Unknown words become suggested cards in the Inbox.
- **Sources:**
  1. **AI-written texts at my level**, played with Android TTS, with different voices per speaker where available. Formats: dialogues, announcements, voicemails, radio or news style, interviews.
     - **Speed rises gradually:** it goes up when my recent accuracy is high (default ≥ 80 % over the last 10 items) and down when accuracy drops. The start speed, step and range are configurable.
     - Difficulty also rises toward B2 as my level estimate grows.
  2. **My own audio + its transcript** (podcast, news clip). I import them, and the AI writes TEF-style questions from the transcript. The audio plays as recorded.
- TTS sounds cleaner than real recordings, so source 2 matters for real exam conditions. The Help screen says so.

#### 7.5.2 Reading (CE)
- **Text types:** ads, notices and signs, forms, emails and letters, news articles, opinion texts.
  - This list is *unverified*: it comes from common prep material, not from the official site. **Before Phase 5, check the real CE document types** on the official site or its sample tests, and replace this list with a sourced one and its check date.
  - Difficulty rises from my level toward B2/C1.
  - Or I paste or photograph my own text, and the AI writes the questions.
- **Exam mode:**
  - 4-option MCQ with a timer. The default time budget matches the real test: 60 min for 40 questions, 1.5 min per question.
  - Free navigation, as in the real test.
- **Practice mode:**
  - A short explanation in the support language (English) after each answer.
  - Unknown words become suggested cards in the Inbox.

#### 7.5.3 Speaking (EO), in the voice tutor (§7.1)
Official format: two role-plays with an examiner. Section A, 5 min: obtain information. Section B, 10 min: present arguments to convince. The scenario details below are app practice choices; check them against the official sample tests before implementing.
- **Section A (5-minute timer):**
  - The AI shows an ad or notice (job, rental, course…).
  - I ask questions with "vous" to get information (target: about 10, configurable). The AI answers briefly, as the advertiser.
- **Section B (10-minute timer):**
  - The AI shows an ad or situation and plays someone who doubts it (e.g. a friend).
  - I have to convince them, and the AI pushes back on every argument.
- **Feedback:** see "Feedback for EE and EO" under §7.5.4. It is built in Phase 6 for EO and extended to EE in Phase 7.

#### 7.5.4 Writing (EE)
- **Section A (25 min, ≥ 80 words):** continue an article. Practice prompt (app choice): the AI writes the start of a short article, e.g. a fait divers.
- **Section B (35 min, ≥ 200 words):** express and justify a point of view. Practice prompt (app choice): e.g. a letter or forum post reacting to a statement.
- Before writing the prompt templates, check the real EE genres against the official sample tests.
- Word counter, timer and accent input help.

**Feedback for EE and EO**
- Rubric criteria: task fulfilment, coherence and cohesion, lexical range, grammatical accuracy; for EO also fluency and interaction. Before implementing, align them with the official assessment criteria.
- Output: an estimated level per section ("unofficial estimate") and the 3–5 most important errors (pedagogy rules, §8).
- The errors go to the Error Log (§7.1).

#### 7.5.5 Full mock exam
- **Format:** all four tests with the **official TEF Canada timing** (today: CO 40 min, CE 60 min, EE 60 min, EO 15 min). Before implementing, check the official site for the timings and the order of the tests.
- **Exam conditions:**
  - audio plays once (official), with no pause (app rule);
  - no hints and no explanations until the end;
  - no going back in CO.
- I can also take one test alone under exam conditions.
- **Result:**
  - an estimated NCLC per skill, compared with the NCLC 7 line and my practice target;
  - saved for the dashboard;
  - weak points become suggested practice.

#### 7.5.6 Skills dashboard
- Estimated NCLC for CO, CE, EE and EO, with a line at **NCLC 7** (the default goal: the Express Entry minimum for the FSW first official language and the French-language category, §2) and a line at **the practice target** (§2).
- Shows the exam-date countdown (§7.5.7) when a date is set.
- Trend over time. Mock exams weigh more than practice.
- **The weakest skill is highlighted**, with suggested practice for it (e.g. "CO is lowest: 3 listening sets in exam mode this week").
- Always labelled **"unofficial estimate"**, with links to the official TEF Canada and IRCC pages.
- **Estimation method:** written down in the code and in Help.
  - It is conservative: when unsure, it rounds down.
  - MCQ skills use accuracy on items of known difficulty; EE/EO use the rubric.
  - Optionally, I can enter my real TEF results; they are converted with the IRCC table and used to calibrate the estimates.

#### 7.5.7 Exam date & countdown
- An optional exam date, not set yet.
- Once it is set, Home and the dashboard show the days left.
- Reminder: results must be less than 2 years old, both when the Express Entry profile is created and when the PR application is submitted (§2). Any expiry date the app works out counts from the test date, IRCC's stricter rule, and is shown with its source and check date.

### 7.6 Daily task (notification)
- Optional morning notification with a "task of the day" (e.g. a 4/3/2 topic, a TEF EO Section A ad, or a practice set for my weakest skill) and the number of due cards.

### 7.7 English test speaking practice (optional)
- The main English goal stays fluent speaking (§2). This mode is extra.
- It is off by default. In Settings I pick one test: **CELPIP-General**, **IELTS General Training** or **PTE Core**. These are the versions IRCC accepts for Express Entry: IELTS must be General Training and PTE must be Core.
- **How it works:**
  - The speaking tasks follow that test's format, with timers for preparation and for speaking.
  - They run in the voice tutor (§7.1).
  - Feedback uses the test's public criteria, with an estimated CLB that is always labelled "unofficial estimate".
- **Format notes** (checked 2026-11-25; verify on the official site before implementing):
  - *IELTS General Training:* a live examiner, recorded, 11–14 min in 3 parts. Part 1: interview, 4–5 min. Part 2: long turn, 1 min to prepare and up to 2 min to speak. Part 3: discussion, 4–5 min. Criteria: fluency and coherence, lexical resource, grammatical range and accuracy, pronunciation.
  - *PTE Core:* answers are recorded through the test interface (the microphone opens for each item), and each response can be recorded only once. The page implies a computer-delivered test with no live examiner but doesn't say so. Items include Read Aloud, Repeat Sentence, Describe Image (25 s to prepare, 40 s to answer), Respond to a Situation (20 s to prepare, 40 s to answer) and Answer Short Question (about 10 s).
  - *CELPIP-General:* computer-delivered, 8 speaking tasks, about 15 min. These details come only from a third-party source and **must be verified on celpip.ca**.
- **IRCC speaking scores.** From the FSW table on the canada.ca Express Entry "Language test results" page, page date 2026-10-16. The separate equivalency-chart page returned 404.

  | Test | CLB 7 | CLB 9 | CLB 10+ |
  |---|---|---|---|
  | CELPIP | 7 | 9 | 10+ |
  | IELTS | 6.0 | 7.0 | 7.5–9.0 |
  | PTE Core | 68–75 | 84–88 | 89+ |

  The Federal Skilled Trades and CEC tables stop at "CLB 9 and above" (CELPIP 9+). The IELTS and PTE Core values are the same in all three programs.

- Note: the extra French CRS points rise from +25 to +50 only if English is CLB 5+ in **all four** abilities (§2). This mode trains only speaking.

---

## 8. Pedagogy rules for all AI prompts
1. I produce first. Give hints before answers, and don't write my answers for me. (Unrestricted AI help can raise practice scores but hurt later performance without AI.)
2. Corrective feedback: prefer prompting me to self-correct over just giving the correct form. Focus on the 3–5 most important errors per session. Short explanations in the support language (English by default; plus a Persian line when "Also explain in Persian" is on), with an example.
3. Keep the tutor's language about one level above mine, mostly high-frequency words. Short turns in voice mode.
4. Explicit grammar is welcome when I ask; compare French with English where it helps, and with Persian when that makes a point clearer (Persian has no grammatical gender and no articles, for example).
5. French nouns always come with their article/gender.
6. Any score (CEFR, NCLC, CLB, TEF, IELTS, CELPIP, PTE) is an unofficial estimate.
7. Don't invent facts (exam rules, grammar rules); say so when unsure.
8. Stay in the target language during conversation unless I switch to English or Persian, or ask for an explanation.
9. Point out English cognates (words that look alike and mean the same) and false friends (words that look alike but mean something else).
10. Teach standard French, as used in TEF Canada; mention Québec usage when it differs.

---

## 9. Backup, restore, import/export (data safety)
- **Backup file:** `remember-backup-YYYYMMDD-HHmm.zip` containing:
  - `database/remember.db`: a consistent DB snapshot made with `VACUUM INTO` (one read transaction, so it is consistent while the app writes)
  - `media/`: every picture and recording, with their file names
  - `settings.json`: every setting with its type, and the app language (no API keys; settings that belong to one installation, like the time of the last backup, stay out)
  - `manifest.json`: format and format version, when it was made, app version, schema version, row counts (decks, presets, note types, notes, note versions, cards, answers, media rows, media files), and the size and SHA-256 of every other file
- **Manual backup** (Home ⋮ → Backup and restore; built 2026-12-05): "Back up now" writes a backup file to a location I choose with the system file picker (Storage Access Framework), starting in Downloads: a local folder, a USB stick, or a cloud app's provider. The backup is made and checked in the app first; the copy written to the chosen place is read back and must be identical.
- **Automatic backup** (Phase 2 part 2; decided 2026-12-05): once a day (WorkManager), also when the app is not open, into the app's own storage (`files/backups/daily/`). On by default, with a switch on the backup screen.
  - A daily backup is a zip like the backup file but holds only `manifest.json`, `settings.json` and the database. Its manifest (format version 2) lists the pictures and recordings the database needs, each with its size and SHA-256 (`separateMedia`), and the app keeps one copy of each in a store named by SHA-256 (`files/backups/media/`). So 17 backups don't hold 17 copies of the media, and a kept backup stays restorable whatever happens later to the media folder (a cleanup of unused files, a restore).
  - Retention: 7 daily + 4 weekly + 6 monthly: the newest backup of each of the last 7 days that have one, of the last 4 weeks and of the last 6 months. A file in the store that no kept backup needs is removed.
  - Restoring a daily backup takes its media from the store; it is checked, confirmed and protected by a safety backup like a restore from a file.
  - "Back up now" stays a complete file (format version 1, media inside): the copy to keep outside the phone or to move by hand. The copy outside the phone that is made automatically goes to Google Drive (§9.1). An optional second folder chosen with the file picker (SAF, `takePersistableUriPermission`) is not part of Phase 2.
  - Also an automatic backup before any schema migration and before any restore.
- **Restore:** pick a zip → validate the manifest, checksums and schema version → safety backup of the current data → replace → restart. Older backups are migrated forward.
  - The check, before anything changes: only the files the format allows (no folders, no "..", nothing outside `media/`), each exactly once; every file in the manifest present with its size and SHA-256 and nothing else; schema version not newer than the app's; SQLite's `integrity_check` of the database; its version and row counts equal to the manifest; `settings.json` readable. The dialog shows when the backup was made, by which app version, what it holds and what the app holds now.
  - The safety backup is a backup file of its own in the app's storage ("Saved before a restore"; the last 3 are kept). Restoring one of them undoes a restore.
  - The database can't be swapped while it is open, so the checked backup is unpacked (each file checked again) into a waiting folder with a "ready" marker written last, and the app restarts. At the next start, before anything opens the database, the database file and the media folder are put in place; every step can run again after an interruption, and a restore that was never ready is discarded without changing anything. Then the settings are brought back, and the numbers that arrived are compared with the manifest.
- **Moving between the app's variants (required before the real app is used; added 2026-12-01):** study happens in the dev app until the real app is ready, so a backup made by one variant (dev, real, UI test) must restore into another. This is how the study data (notes, cards with their schedules, the whole review history, pictures and recordings, settings, the list of installed lessons) moves from the dev app into the real app.
  - The backup carries no application ID; restore checks only the manifest, the checksums and the schema version.
  - After a restore the app shows what arrived (notes, cards, answers, media files) next to the numbers in the manifest, and they must match.
  - Nothing is deleted from the app the backup came from. It stays as it is until I remove it myself.
  - The move is tested end to end (dev → real on the emulator, with studied cards and media) before it is done with real data.

### 9.1 Backup to my own Google Drive (Phase 2; added 2026-11-29)
**Requirement.** Each user's data is backed up to **their own Google Drive**, so they can move all decks with their full review history to another phone, or restore everything if the phone breaks.
- "Back up now", automatic daily backups, and "Restore" on a new phone (also offered on first start when a backup is found).
- A backup holds cards, review history, media and settings, **never API keys**.
- Each user's data goes only to their own Drive. Nothing goes to the developer or to any other server.
- This is backup and restore, not live sync. Two-way sync between phones used at the same time is a separate, bigger idea for later.

**Options researched (2026-11-29).**
- **(a) System file picker (SAF) with a Google Drive location.**
  - Pros: no Google Cloud setup, no sign-in code, nothing to register; works the same for anyone who builds the app; works with any provider (local folder, USB, Nextcloud, Drive).
  - Cons: Google Drive's document provider is reported **not to support picking a folder** (`ACTION_OPEN_DOCUMENT_TREE`; a provider needs `FLAG_SUPPORTS_IS_CHILD` for that), so the app can't keep a folder of dated backups there. The fallback is one file chosen once with `ACTION_CREATE_DOCUMENT` and overwritten every day: no history of backups, and a bad backup replaces the last good one. Background writes go through the Drive app, which uploads later; failures are hard to see. Reports are third-party and not recent: **confirm with a test on a device before deciding.**
- **(b) Google Drive API (REST v3) with Google sign-in and a narrow scope.**
  - Scopes: `drive.file` (only files the app created; they are visible to the user in a "Remember backups" folder) or `drive.appdata` (a hidden app folder the user can't see; it is deleted when the user removes the app from Drive). **Both are non-sensitive scopes: Google's app verification is not mandatory**, only an optional "brand verification" to show the app name and logo on the consent screen.
  - Android side: `AuthorizationClient` from Google Play services (`Identity.getAuthorizationClient(…).authorize(…)` with the Drive scope) returns an access token on the phone; no server and no refresh token stored on the device. Once I have agreed, later calls work silently, so a WorkManager job can back up every day; if consent is needed again, the job stops and the app asks me.
  - Google Cloud setup, once per signing key: a Google Cloud project, the OAuth consent screen (External, **"In production"**: in "Testing" mode grants expire after 7 days), the Drive API enabled, and an OAuth client of type **Android** with the package name and the **SHA-1 of the signing certificate**. No client secret or API key goes into the app or the repository.
  - **For people who build from source:** their signing key differs, so they create their own Google Cloud project and Android OAuth client (free, about 15 minutes; steps in the README). The app can't tell beforehand whether Google knows it (no client ID is in the code), so a build without one shows the Drive option and, on "Connect", says that Drive is not set up for this copy, with its package name and signing SHA-1 and a link to the steps. Manual backups with the file picker always work.
  - Cons: a dependency on Google Play services (`play-services-auth`, to be approved, CLAUDE.md rule 7); the consent screen shows the developer contact address of the Cloud project; the app needs network access for this feature only.
- **(c) Android's own backup** (Auto Backup to the Google account) is not used: limited to 25 MB per app (too small with media), restored only when the app is installed, with no "Back up now" or choice of backup, and it is turned off on purpose (§3).

**Checked again on 2026-12-05 (official Google pages):** `play-services-auth` 22.0.0 removed Google Sign-In; `AuthorizationClient` is the way to a Drive token. The Google Auth Platform now has a **Personal** user type: only the Google account that created the project can authorize, no verification, no unverified-app screen, no 7-day expiry (a one-time choice per project; not offered for this project, so not used). Background use of `authorize()` from a WorkManager job is not documented officially and is tested before relying on it. No official word on Drive's file-picker provider; the old reports (no folder picking) still stand. The plan and the decisions are in `docs/PROGRESS.md` (Phase 2, part 2).

**Decided 2026-12-05 (the owner took every recommendation; details in `docs/PROGRESS.md`, Phase 2 part 2):**
- (b), the Drive REST API with `drive.file`, next to the file-picker backups.
- The Google Cloud project has the user type **External** and is published **in production** (changed 2026-12-05). **Any Google account can connect, and each person's backups go only to that person's own Drive**: the app talks to Google from the phone, and nothing reaches the developer. With only `drive.file`, a non-sensitive scope, Google requires no verification and sets no user cap; until the brand is verified, Google's consent screen shows the app's domain instead of its name.
- The Branding page links to the project's website on GitHub Pages (`docs/`): home page https://hamidbahreini.github.io/remember/, privacy policy `…/privacy.html`, terms of service `…/terms.html`; authorized domain `hamidbahreini.github.io`. Before Google's consent screen, the app says in its own words what it will do in Drive and links to the privacy policy.
- Other people use the release build, signed with the owner's key (an Android OAuth client matches the package name and the signing key). People who build the app with their own key create their own Cloud project (README).
- **Each picture and recording is uploaded only once**, named by its SHA-256, into a media folder next to the backups. A daily backup on Drive is only the database, the settings and the manifest, which lists the media it needs by SHA-256 (the same format as the daily backups in the app, §9). A media file is removed from Drive (to its trash) only when no kept backup needs it.
- Once a day, uploads on any internet connection, Wi-Fi or mobile data (backups are small), except mobile data while roaming abroad; there is no Wi-Fi setting (changed 2026-12-05; it can come back if someone asks). Without waiting for the charger. Problems show on the backup screen, and on Home only when I must act or when nothing reached Drive for more than 2 days, without Android notifications. The dev app has its own OAuth client and its own folder ("Remember Dev backups"). A fresh installation offers "Restore from a backup" on its first start. No encryption for now.

**How the uploads work (task 2.15; the owner's additions of 2026-12-05).**
- **The folder** (the owner's request of 2026-12-06, task 3.8). The app uses the folder it made before: by its id, or, after a reconnection, by its name wherever I moved it in My Drive. Only when there is none does it make one, at the top of My Drive, and then it says so: I can move the folder anywhere in My Drive, and the app keeps using it. The notice before Google's screen says the app keeps the backups in its folder and makes it if it isn't there yet.
- **Layout in the backup folder.** For each daily backup: the app's own zip, `remember-daily-YYYYMMDD-HHmmss-TAG.zip`, and its record `remember-daily-YYYYMMDD-HHmmss-TAG.json`. Pictures and recordings go once each into the subfolder `media`, named by their SHA-256. Every file the app uploads carries private app properties (`remember` = backup, record or media; `device` = the installation id), visible only to the app.
- **Which phone made it.** Each installation makes a random id once (32 hexadecimal digits; never in a backup; a restore keeps it). `TAG` is its first 8 digits. The record names the phone (id and model, e.g. "Google Pixel 7"), the zip (size, SHA-256, MD5), every media file it needs (size, SHA-256, MD5) and the backup's manifest.
- **Complete or nothing.** The order is: the pictures and recordings that are missing in Drive, then the zip, then the record, last. After each upload, the size and checksum Drive reports must equal the phone's (SHA-256, or MD5 where Drive reports no SHA-256); a file that arrived different is moved to the trash again and the upload counts as failed. A backup counts as complete only when its record is there and readable, and the zip and every media file it names are in Drive with matching checksums. A cut-off upload (no network, a restart) never looks complete: the next run finds what is already there and complete, sends the rest, and reuses nothing that doesn't match.
- **Retention, per phone.** After a complete upload, the phone thins out only its own complete backups (the same 7 daily + 4 weekly + 6 monthly as §9, by the time in the record), and never the newest complete one. Removing means moving to Drive's trash (Drive deletes it after 30 days), and only for files the app made, in its own folders, with its own names and properties, and with this phone's id. Half an upload of this phone (a zip without its record, or the reverse) is removed once it is more than a day old, unless it is the one being uploaded or its other half is somewhere in my Drive. A picture or recording is removed only when no record needs it (of any phone, including backups I moved out of the folder to keep them: the app finds its own files anywhere in my Drive by their private properties), it is more than a day old, and every one of those records could be read. "More than a day old" counts by Drive's clock as well as the phone's, so a phone whose clock runs ahead can't take what another phone is uploading at that moment. Nothing is removed when the upload just made (that very zip, by its SHA-256) is not complete. An upload whose answer has no checksum is checked again before it counts as different. Another phone's files are never removed, so two phones on one account (an old and a new one, or a reinstall) can't destroy each other's backups.
- **When.** After every daily backup, at once after connecting, with "Back up to Drive now" (Backup and restore → Google Drive: a fresh daily backup, then its upload at once, or "Waiting for an internet connection"), and at each start of the app if the newest daily backup has not reached Drive. One upload job at a time (WorkManager), waiting for an internet connection that is not roaming (`NOT_ROAMING`: mobile data abroad waits; Wi-Fi abroad is fine). Battery Saver holds an upload while the app is closed (Android cuts the network of apps in the background); opening the app lets it run at once (seen on a phone, 2026-12-06), so the backup screen has no line about it: while the screen is open, the wait is already over.
- **Problems.** Network errors, a busy Drive and Drive's rate limits are retried quietly (WorkManager, from 15 minutes on, further apart each time). Google's access removed (consent needed again) or Drive full stop the uploads and show on Home and the backup screen: "Reconnect" opens Google's screen for the same account; Drive full asks me to free space. Home also tells me when no upload succeeded for more than 2 days (or none since Drive was connected), and when the daily backups in the app fail and none worked for more than 2 days. If the backup folder was deleted in Drive, the app makes a new one and tells me on the backup screen. The backup screen shows the last successful upload and what the upload waits for.
- **Proven to come back.** A test brings a backup from the files in a fake Drive to a fresh phone (zip and media checked against the record) and restores it with the existing restore.

**Restore from Drive (task 2.16; the owner's additions of 2026-12-06).**
- **Where.** Backup and restore → "Restore from Google Drive…", and on Home while the app holds no study of mine (a fresh install or cleared data, which has only the built-in lessons: no answer, no note of my own, no note I or the AI changed): a card "New on this phone?" with "From Google Drive", "From a file" and "Not now" (which hides it for good on this installation). Without a connection to Drive, the app's notice and Google's screen come first, then the list.
- **The list.** Every complete backup in the app's folder (§9.1 "Complete or nothing"), of every phone, newest first. Each shows when it was made, the phone that made it ("This phone (…)" for this installation's own), the app version, and how many notes, cards and answers (reviews) it holds. Backups that are not complete are not offered. If the connected folder is gone, the app's folder of the same name is used. Listing only reads Drive.
- **Download first, change later.** Choosing one downloads the zip and every picture and recording it needs into a temporary folder of the app (`cache/restore-drive`), each checked against the record (size and SHA-256) as it arrives, then the whole backup is checked like any other (§9). Pictures and recordings the app keeps already in its own store (§9) are not downloaded again; they are checked the same way. Only then am I asked, with the same question as a restore from a file: what the backup holds against what the app holds now, the phone it came from, and that a safety copy of my data is made first. If anything fails or breaks off before that (no network, access removed, a file in Drive that is not the one its record names, too little space), the temporary folder is removed and nothing else has changed; the screen says why. "Cancel" removes the download too.
- **A new phone.** A fresh install connects to the same Google account, finds the app's folder by its name, and lists the backups the other phones made there. After a restore, the new phone keeps its own installation id (a restore never brings one back), so it uploads under its own name and only ever thins out its own backups; the old phone's backups and the pictures they need stay.
- **No empty backups in Drive.** Each backup's manifest says whether it holds study of mine (as above). One that doesn't is not uploaded, so a fresh install that connects to Drive never puts a backup with only the built-in lessons at the top of the list. If the newest daily backup was made before my study came (a new phone connected before its restore), the upload makes a fresh daily backup first, so the new phone's first upload holds what was restored.

**Proposal: (b) with `drive.file`, next to the file-picker backups.**
- Visible files in "Remember backups" on my Drive, which I can download or delete myself, survive removing the app's access, and can be checked outside the app. Dated backup files with the same retention as local backups (7 daily + 4 weekly + 6 monthly).
- Restore on a new phone: sign in, the app lists the backups it made, I pick one.
- Uploads only on Wi-Fi by default; a backup is written locally first and then uploaded, so a failed upload never loses data.
- Optional: encrypt backups with a passphrase I choose (AES-GCM), so Google can't read their content. Losing the passphrase means losing the backup, and the app says so. **Not now** (decided 2026-12-05); kept as an idea for later.
- Before building: test (a) and (b) on a device with a test Google account, and confirm the current Google docs (CLAUDE.md rule 4).
- **Export:** CSV per deck (fields + tags + guid) and full JSON (all DB data, including review logs, sessions and the error log; settings without API keys; never secrets). **Import:** CSV (map columns; update by guid or first field) and JSON.
- **Anki interop (Phase 8):** import `.apkg` (notes, note types → templates, media; review history optional, converted to ReviewLog with FSRS states recomputed). Export `.apkg` (legacy schema), so my data can always go back to Anki. Use genanki and the Anki manual as format references.
- **Signing key:** release builds (the real app, §3) are signed with my own keystore, created in Phase 0.
  - The keystore and its `keystore.properties` (passwords) live in `~/.remember-keys/` (builds made before the rename used `~/.yaad-keys/`, which still works), outside the repo. `keystore.properties` is also gitignored.
  - Explain how I back up the keystore and its passwords. Without them, updates can't be installed over the existing app.
  - The dev app (`io.github.hamidbahreini.remember.dev`) is separate, so testing never risks the real app's data.
- **Never uninstall without a backup.** Show this warning on the backup screen.

### 9.2 Add cards from text (2026-12-08)
So I can keep adding study material on my own without a new build. A simplified form of the CSV import above; export and JSON wait.
- A deck's menu has "Add cards from text…". I choose a card type: in a French deck French Word, Cloze, Phrase or Basic; in an English deck Phrase, Cloze, Basic or Basic + reverse.
- "Copy the prompt for Gemini" copies a prompt for the Gemini app (or any chatbot), in English, with an optional topic and the number of cards (20 unless I type another, at most 100): one card per line, a header line with the column names, fields separated by " | " (French and English text never use "|", and it survives copying on the phone), everything in one code block. It gives my level for the deck's language (§2), asks for meanings in English (simple English in an English deck), nouns with their article, and the gender (m/f) wherever the article doesn't show it (l', les, des). For a Cloze, the gap is written `{{c1::…}}`. A Persian meaning column only when "Also explain in Persian" is on.
- I paste the answer, or open a text file. The app accepts what Gemini usually writes without cleaning by hand: a code block, a Markdown table (outer pipes and the separator line), " | " lines, tab-separated lines, and CSV with quotes. A header line maps columns by name (in any order, unknown columns named as a warning), even when other lines come before it (Gemini often writes a sentence first); a line under it may leave out only its last field. Without a header, the columns must be in the prompt's order (a French Word line may leave out the Persian meaning at the end). If I paste the prompt itself instead of Gemini's answer, the app says so and adds nothing. The keyboard is asked not to capitalize or correct what I type in the answer field, and the field stays above the keyboard. `**bold**` becomes bold, and a space before ? ! : ; becomes a no-break space (French typography); other text is taken as written.
- A preview before anything is added: the notes to add; the ones skipped because my cards already have a note of that type with the same word (French Word), gap sentence (Cloze), phrase (Phrase) or front (Basic), in any deck, which the preview names, or because the paste repeats it (case, spaces and the kind of apostrophe don't count); each line that can't be read, with its line number and why (too few or too many columns, an empty required field, a Cloze without a gap); a French noun whose gender the article shows (le, la, un, une) gets it from the article, otherwise a warning.
- "Add N notes" adds them with source "import"; their history says "by the app or an import". Every note of the batch gets the tag `import-YYYY-MM-DD` (a second batch the same day `import-YYYY-MM-DD-2`, and so on), so Browse finds the batch by its tag and removes it (hold a note, "Select all", "Delete"); the message after adding says how. Undo right after the import removes the whole batch.
- New cards come in the order of the paste; a French Word's listening card comes before its say-it card, as in the built-in lessons.
- Audio is text-to-speech, as on every card without a recording. Pictures can be added afterwards in the editor.

---

## 10. Roadmap
Each phase ends with an APK on my phone, verified there by Claude, and a short checklist in English of what is left for me to check.
- **Phase 0 — Setup.**
  - Check/install the toolchain: SDK command-line tools in WSL, JDK, adb. Android Studio on Windows is only for the emulator.
  - Create the project (`:app`, `:srs`), version catalog, Hilt, a Compose theme with RTL, git + `.gitignore`.
  - Build variants and the signing key (§3, §9). Screenshot tests (§3). `scripts/run.sh` (build → install → open).
  - Create `docs/PROGRESS.md`, `docs/IDEAS.md` and `THIRD_PARTY_NOTICES.md`.
  - Run on the Windows emulator and on my phone (USB or wireless debugging).
  - ✅ The app opens on my phone and `./gradlew test` passes.
- **Phase 1 — Offline study core:** §4 study-core entities, §5.1 note types & templates, §5.2 FSRS-6 with parity tests, §5.3 review, §5.4 browse/edit, §5.5 media (camera/gallery, TTS), §5.6 basic stats, §5.7 the first built-in lessons, en/fa UI.
  - Also: exam date + countdown on Home, and the practice target (§2, §7.5.7). Small and offline.
  - ✅ I can add 30 cards with pictures and review them for 3 days without problems.
- **Phase 2 — Data safety:** §9 backup, restore, CSV and JSON, and §9.1 backup to my own Google Drive (decide between the options first). Local backup and restore come first, with the move of the study data from the dev app into the real app (§9) as their first real use.
  - ✅ I back up to a Drive folder, clear the app's data, restore, and everything (including review history) is identical.
- **Phase 3 — AI foundation + Ask AI:** §6.1–6.4.
  - ✅ I can ask about a card with both providers and see the usage/cost. (For now with Gemini only, §6.1; Claude when it is added.)
- **Phase 4 — Inbox + card generation:** §6.5–6.6, plus undo of accepted AI edits. This reuses the NoteVersion history from Phase 1 (`changedBy = ai`).
- **Phase 5 — AI images + TEF comprehension:**
  - §6.7 AI images;
  - §7.5.1 listening (CO) and §7.5.2 reading (CE): practice and exam modes, AI texts, my own texts and audio, the TTS speed ladder;
  - §7.5.6 skills dashboard v1, with CO and CE data and the exam-date countdown (§7.5.7).
  - ✅ I do a CO set in exam mode (audio plays once) and a timed CE set, and the dashboard shows estimated CO/CE NCLC labelled "unofficial estimate".
- **Phase 6 — Voice tutor v1 + TEF speaking:**
  - §7.1–7.2, plus the Error Log screens, plus `{{type:Field}}` (§5.1, deferred from Phase 1; approved with the plan);
  - §7.5.3 EO Sections A/B with timers, and the EO part of "Feedback for EE and EO" (§7.5.4);
  - §7.7 English test speaking (optional).
  - ✅ I do EO Section A and B by voice and get rubric feedback with an estimated level; my errors reach the Error Log.
- **Phase 7 — Drills, writing & full mock exam:**
  - §7.3 drills;
  - §7.5.4 EE Sections A/B (the feedback rubric from Phase 6, extended to EE);
  - §7.5.5 full mock exam with the official TEF Canada timing;
  - §7.5.6 complete dashboard: all four skills, weakest-skill suggestions;
  - §7.6 daily task.
  - ✅ I complete a full mock exam with the official timing and see estimated NCLC for all four skills against the NCLC 7 line and my target.
- **Phase 8 — Optional:**
  - Anki `.apkg` import/export.
  - Gemini Live realtime voice behind `RealtimeVoiceSession`.
  - FSRS parameter optimization through exported logs.
  - Home-screen widget.
  - A newer FSRS version once it is stable.

---

## 11. Non-goals (v1)
Multiple users, my own cloud sync server, Play Store release, iOS, on-device FSRS optimizer, automatic pronunciation scoring.

---

## 12. References (check current versions before implementing)
- Claude API docs: https://docs.claude.com
- Gemini API docs: https://ai.google.dev/gemini-api/docs. Image generation: https://ai.google.dev/gemini-api/docs/image-generation
- py-fsrs (MIT; reference FSRS-6 implementation): https://github.com/open-spaced-repetition/py-fsrs. Other ports: https://github.com/open-spaced-repetition/awesome-fsrs
- Anki manual (template syntax, packaged decks): https://docs.ankiweb.net
- genanki (reference for the .apkg structure): https://github.com/kerrickstaley/genanki
- Android developers: https://developer.android.com
- TEF Canada (official, Le français des affaires / CCI Paris Île-de-France):
  - format: https://www.lefrancaisdesaffaires.fr/en/candidate/test-evaluation-francais/tef-canada/examination/
  - overview: https://www.lefrancaisdesaffaires.fr/en/candidate/test-evaluation-francais/tef-canada/presentation/
  - results and scoring: https://www.lefrancaisdesaffaires.fr/en/candidate/test-evaluation-francais/tef-canada/results/
  - 2023 format change: https://www.lefrancaisdesaffaires.fr/evolutions-tef-2023/
- IRCC (canada.ca):
  - language tests and the TEF→NCLC table: https://www.canada.ca/en/immigration-refugees-citizenship/services/immigrate-canada/express-entry/documents/language-requirements/language-testing.html
  - English test → CLB: https://www.canada.ca/en/immigration-refugees-citizenship/services/immigrate-canada/express-entry/documents/language-test.html
  - CRS grid: https://www.canada.ca/en/immigration-refugees-citizenship/services/immigrate-canada/express-entry/eligibility/criteria-comprehensive-ranking-system/grid.html
  - category-based selection: https://www.canada.ca/en/immigration-refugees-citizenship/services/immigrate-canada/express-entry/rounds-invitations/category-based-selection.html
- English tests (official):
  - IELTS General Training speaking: https://ielts.org/take-a-test/test-types/ielts-general-training-test/ielts-general-training-format-speaking
  - PTE Core: https://www.pearsonpte.com/pte-core/test-format/speaking-writing/
  - CELPIP: https://www.celpip.ca
- Roborazzi (screenshot tests): https://github.com/takahirom/roborazzi. Robolectric: https://robolectric.org
