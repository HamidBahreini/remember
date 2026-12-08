package io.github.hamidbahreini.remember.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import io.github.hamidbahreini.remember.ai.PriceTable
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.media.ImageImport
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * My settings that are not secret (SPEC §3). They are stored in the file `settings` and belong in backups.
 * API keys never go here: they have their own, encrypted file (`ApiKeyStore`).
 */
@Singleton
class AppSettings(private val store: DataStore<Preferences>) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(storeFor(context))

    /** The day of my TEF Canada exam, or null while I haven't set one (SPEC §7.5.7). */
    val examDate: Flow<LocalDate?> = store.data.map { preferences ->
        try {
            preferences[ExamDate]?.let(LocalDate::parse)
        } catch (_: DateTimeParseException) {
            null // an unreadable value counts as "not set"
        }
    }

    /**
     * I closed Home's offer to restore a backup on this new installation ("Not now"). It belongs to this installation:
     * a backup never carries it, and a restore keeps it.
     */
    val restoreOfferDismissed: Flow<Boolean> = store.data.map { it[RestoreOfferDismissedKey] == true }

    suspend fun setRestoreOfferDismissed() {
        store.edit { it[RestoreOfferDismissedKey] = true }
    }

    suspend fun setExamDate(date: LocalDate?) {
        store.edit { preferences ->
            if (date == null) preferences.remove(ExamDate) else preferences[ExamDate] = date.toString()
        }
    }

    /** The built-in lessons that have been added to my decks, as "key:version". They are never added twice. */
    val installedLessons: Flow<Set<String>> = store.data.map { it[InstalledLessons].orEmpty() }

    suspend fun markLessonInstalled(lesson: String) {
        store.edit { it[InstalledLessons] = it[InstalledLessons].orEmpty() + lesson }
    }

    /**
     * The SHA-256 of the introduction the app wrote into a lesson's deck, by lesson key. A newer lesson
     * version replaces the introduction only while it still has this fingerprint (I haven't changed it).
     */
    fun lessonIntroHash(lessonKey: String): Flow<String?> = store.data.map { it[stringPreferencesKey("lesson_intro_$lessonKey")] }

    suspend fun setLessonIntroHash(lessonKey: String, hash: String) {
        store.edit { it[stringPreferencesKey("lesson_intro_$lessonKey")] = hash }
    }

    /** How fast [language] is read aloud, in percent of the voice's normal speed (see [SpeechSpeed]). */
    fun speechSpeed(language: DeckLanguage): Flow<Int> = store.data.map { preferences ->
        (preferences[speedKey(language)] ?: SpeechSpeed.defaultFor(language)).coerceIn(SpeechSpeed.Min, SpeechSpeed.Max)
    }

    suspend fun setSpeechSpeed(language: DeckLanguage, percent: Int) {
        store.edit { it[speedKey(language)] = percent.coerceIn(SpeechSpeed.Min, SpeechSpeed.Max) }
    }

    /** The longest side of a stored picture, in pixels (SPEC §5.5). A setting from task 1.16 on. */
    val imageMaxSide: Flow<Int> = store.data.map { (it[ImageMaxSideKey] ?: ImageImport.DefaultMaxSide).coerceIn(256, 4096) }

    /** What counts as "done for today" (SPEC §5.6). */
    val dailyGoal: Flow<DailyGoal> = store.data.map { preferences ->
        DailyGoal(
            kind = if (preferences[GoalKindKey] == "minutes") GoalKind.Minutes else GoalKind.Cards,
            minutes = (preferences[GoalMinutesKey] ?: DailyGoal.DefaultMinutes).coerceIn(DailyGoal.MinMinutes, DailyGoal.MaxMinutes),
            restDay = preferences[RestDayKey] ?: true,
        )
    }

    suspend fun setDailyGoal(goal: DailyGoal) {
        store.edit {
            it[GoalKindKey] = if (goal.kind == GoalKind.Minutes) "minutes" else "cards"
            it[GoalMinutesKey] = goal.minutes.coerceIn(DailyGoal.MinMinutes, DailyGoal.MaxMinutes)
            it[RestDayKey] = goal.restDay
        }
    }

    /** The study days on which I met my daily goal, as ISO dates. The streak is counted from these. */
    val goalMetDays: Flow<Set<LocalDate>> = store.data.map { preferences ->
        preferences[GoalMetDaysKey].orEmpty().mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()
    }

    suspend fun markGoalMet(day: LocalDate) {
        store.edit { it[GoalMetDaysKey] = it[GoalMetDaysKey].orEmpty() + day.toString() }
    }

    val theme: Flow<ThemeChoice> = store.data.map { ThemeChoice.of(it[ThemeKey]) }

    suspend fun setTheme(theme: ThemeChoice) {
        store.edit { it[ThemeKey] = theme.code }
    }

    /** Whether a card's audio starts by itself when the card or its answer is shown (SPEC §5.3). On by default. */
    val autoplay: Flow<Boolean> = store.data.map { it[AutoplayKey] ?: true }

    suspend fun setAutoplay(on: Boolean) {
        store.edit { it[AutoplayKey] = on }
    }

    /** The hour at which a study day starts (0–23; 4 by default), so that studying after midnight counts for the evening. */
    val dayStartHour: Flow<Int> = store.data.map { (it[DayStartKey] ?: DefaultDayStartHour).coerceIn(0, 23) }

    suspend fun setDayStartHour(hour: Int) {
        store.edit { it[DayStartKey] = hour.coerceIn(0, 23) }
    }

    /** The voice [language] is read in, for example "fr_FR" or "fr_CA" (see [Voices]). */
    fun voice(language: DeckLanguage): Flow<String> = store.data.map { Voices.valid(language, it[voiceKey(language)]) }

    suspend fun setVoice(language: DeckLanguage, locale: String) {
        store.edit { it[voiceKey(language)] = Voices.valid(language, locale) }
    }

    val profile: Flow<LearnerProfile> = store.data.map { preferences ->
        LearnerProfile(
            nativeLanguage = preferences[NativeLanguageKey].orEmpty(),
            alsoExplainInPersian = preferences[AlsoPersianKey] ?: false,
            frenchLevel = preferences[FrenchLevelKey].orEmpty(),
            englishLevel = preferences[EnglishLevelKey].orEmpty(),
        )
    }

    suspend fun setProfile(profile: LearnerProfile) {
        store.edit {
            it[NativeLanguageKey] = profile.nativeLanguage
            it[AlsoPersianKey] = profile.alsoExplainInPersian
            it[FrenchLevelKey] = profile.frenchLevel
            it[EnglishLevelKey] = profile.englishLevel
        }
    }

    /**
     * "Learn ahead" in minutes (0, 5, 10 or 20): when only cards in their learning steps are left, the next one may
     * come up to this much before it is due. 0, the default, shows it only when it is due; until then the study
     * screen counts down.
     */
    val learnAheadMinutes: Flow<Int> = store.data.map { preferences -> preferences[LearnAheadKey]?.takeIf { it in LearnAheadChoices } ?: DefaultLearnAheadMinutes }

    suspend fun setLearnAheadMinutes(minutes: Int) {
        require(minutes in LearnAheadChoices) { "Learn ahead is one of $LearnAheadChoices minutes, not $minutes" }
        store.edit { it[LearnAheadKey] = minutes }
    }

    /** When I last saved a backup to a file. It belongs to this installation, so backups don't carry it. */
    val lastBackupAt: Flow<Instant?> = store.data.map { preferences -> preferences[LastBackupAt]?.let(Instant::ofEpochMilli) }

    suspend fun setLastBackupAt(at: Instant) {
        store.edit { it[LastBackupAt] = at.toEpochMilli() }
    }

    /** Whether the app makes a backup in its own storage every day (SPEC §9). On by default. */
    val automaticBackups: Flow<Boolean> = store.data.map { it[AutomaticBackupsKey] ?: true }

    suspend fun setAutomaticBackups(on: Boolean) {
        store.edit { it[AutomaticBackupsKey] = on }
    }

    /** Why the last automatic backup failed, and when; null once one succeeds. It belongs to this installation. */
    val automaticBackupFailure: Flow<AutomaticBackupFailure?> = store.data.map { preferences ->
        preferences[AutomaticBackupFailedAt]?.let { AutomaticBackupFailure(Instant.ofEpochMilli(it), preferences[AutomaticBackupFailureDetail].orEmpty()) }
    }

    suspend fun setAutomaticBackupFailure(failure: AutomaticBackupFailure?) {
        store.edit { preferences ->
            if (failure == null) {
                preferences.remove(AutomaticBackupFailedAt)
                preferences.remove(AutomaticBackupFailureDetail)
            } else {
                preferences[AutomaticBackupFailedAt] = failure.at.toEpochMilli()
                preferences[AutomaticBackupFailureDetail] = failure.detail
            }
        }
    }

    /**
     * The Google account my backups go to, and the id of their folder in its Drive (SPEC §9.1); null while Drive is
     * not connected. It belongs to this installation: a backup never carries it, and a restore keeps it.
     */
    val driveAccount: Flow<DriveAccount?> = store.data.map { preferences ->
        val email = preferences[DriveAccountKey]
        val folder = preferences[DriveFolderKey]
        if (email.isNullOrBlank() || folder.isNullOrBlank()) null else DriveAccount(email, folder)
    }

    /** Sets the account and folder; null disconnects Drive and forgets everything about its uploads too. */
    suspend fun setDriveAccount(account: DriveAccount?) {
        store.edit { preferences ->
            if (account == null) {
                for (key in DriveStatusKeys) preferences.remove(key)
                preferences.remove(DriveAccountKey)
                preferences.remove(DriveFolderKey)
            } else {
                preferences[DriveAccountKey] = account.email
                preferences[DriveFolderKey] = account.folderId
            }
        }
    }

    /** How the uploads to Drive go: the last one that succeeded, and what I must know or do. This installation's only. */
    val driveStatus: Flow<DriveStatus> = store.data.map { preferences ->
        DriveStatus(
            connectedAt = preferences[DriveConnectedAtKey]?.let(Instant::ofEpochMilli),
            lastUploadAt = preferences[DriveUploadedAtKey]?.let(Instant::ofEpochMilli),
            problem = preferences[DriveProblemKey]?.let { kind ->
                DriveProblemKind.entries.firstOrNull { it.name == kind }?.let { known ->
                    DriveProblem(known, Instant.ofEpochMilli(preferences[DriveProblemAtKey] ?: 0), preferences[DriveProblemDetailKey].orEmpty())
                }
            },
            folderRenewedAt = preferences[DriveFolderRenewedKey]?.let(Instant::ofEpochMilli),
        )
    }

    /** Drive was just connected (or connected again): earlier problems are gone. */
    suspend fun setDriveConnected(at: Instant) {
        store.edit { preferences ->
            preferences[DriveConnectedAtKey] = at.toEpochMilli()
            preferences.remove(DriveProblemKey)
            preferences.remove(DriveProblemAtKey)
            preferences.remove(DriveProblemDetailKey)
        }
    }

    /**
     * Drive was connected by an older version of the app, which kept no time: counts it as connected [now], so Home
     * can still tell me when no upload succeeds for days. Changes nothing when not connected or the time is known.
     */
    suspend fun ensureDriveConnectedAt(now: Instant) {
        store.edit { preferences ->
            val connected = !preferences[DriveAccountKey].isNullOrBlank() && !preferences[DriveFolderKey].isNullOrBlank()
            if (connected && preferences[DriveConnectedAtKey] == null) preferences[DriveConnectedAtKey] = now.toEpochMilli()
        }
    }

    /** A backup reached Drive complete at [at]: any problem is over. */
    suspend fun setDriveUploaded(at: Instant) {
        store.edit { preferences ->
            preferences[DriveUploadedAtKey] = at.toEpochMilli()
            preferences.remove(DriveProblemKey)
            preferences.remove(DriveProblemAtKey)
            preferences.remove(DriveProblemDetailKey)
        }
    }

    suspend fun setDriveProblem(problem: DriveProblem?) {
        store.edit { preferences ->
            if (problem == null) {
                preferences.remove(DriveProblemKey)
                preferences.remove(DriveProblemAtKey)
                preferences.remove(DriveProblemDetailKey)
            } else {
                preferences[DriveProblemKey] = problem.kind.name
                preferences[DriveProblemAtKey] = problem.at.toEpochMilli()
                preferences[DriveProblemDetailKey] = problem.detail
            }
        }
    }

    /** The backup folder was gone from Drive and the app made a new one at [at] (null: I have read the notice). */
    suspend fun setDriveFolderRenewed(at: Instant?) {
        store.edit { preferences -> if (at == null) preferences.remove(DriveFolderRenewedKey) else preferences[DriveFolderRenewedKey] = at.toEpochMilli() }
    }

    /**
     * This installation's id in the names of its backups in Drive (SPEC §9.1): 32 random hexadecimal digits, made
     * the first time it is needed. Never in a backup, and a restore keeps it, so a phone always knows its own backups.
     */
    suspend fun installationId(): String {
        var id = ""
        store.edit { preferences ->
            id = preferences[InstallationIdKey]?.takeIf { InstallationIdPattern.matches(it) }
                ?: java.util.UUID.randomUUID().toString().replace("-", "").also { preferences[InstallationIdKey] = it }
        }
        return id
    }

    /** When the last daily backup succeeded (SPEC §9); this installation's only. */
    val automaticBackupAt: Flow<Instant?> = store.data.map { preferences -> preferences[AutomaticBackupAtKey]?.let(Instant::ofEpochMilli) }

    suspend fun setAutomaticBackupAt(at: Instant) {
        store.edit { it[AutomaticBackupAtKey] = at.toEpochMilli() }
    }

    /** Every setting by its name, for a backup (SPEC §9). Settings of this installation only are left out. */
    suspend fun backupValues(): Map<String, Any> =
        store.data.first().asMap().filterKeys { it.name !in InstallationOnly }.mapKeys { it.key.name }

    /**
     * Replaces my settings with [values] from a backup: every setting that is not in it goes back to its default.
     * Settings of this installation only stay as they are. A value of a type settings never use is skipped.
     */
    suspend fun restoreValues(values: Map<String, Any>) {
        store.edit { preferences ->
            for (key in preferences.asMap().keys.toList()) {
                if (key.name !in InstallationOnly) preferences.minusAssign(key)
            }
            for ((name, value) in values) {
                if (name in InstallationOnly) continue
                when (value) {
                    is String -> preferences[stringPreferencesKey(name)] = value
                    is Boolean -> preferences[booleanPreferencesKey(name)] = value
                    is Int -> preferences[intPreferencesKey(name)] = value
                    is Long -> preferences[longPreferencesKey(name)] = value
                    is Float -> preferences[floatPreferencesKey(name)] = value
                    is Double -> preferences[doublePreferencesKey(name)] = value
                    is Set<*> -> preferences[stringSetPreferencesKey(name)] = value.filterIsInstance<String>().toSet()
                }
            }
        }
    }

    /** The model and thinking level of an AI [feature] (SPEC §6.1). */
    fun aiFeature(feature: AiFeature): Flow<AiFeatureSettings> = store.data.map { preferences ->
        val default = AiFeatureSettings.defaultFor(feature)
        AiFeatureSettings(
            model = preferences[aiModelKey(feature)]?.takeIf { it.isNotBlank() } ?: default.model,
            thinking = ThinkingLevel.of(preferences[aiThinkingKey(feature)]) ?: default.thinking,
        )
    }

    suspend fun setAiFeature(feature: AiFeature, settings: AiFeatureSettings) {
        store.edit {
            it[aiModelKey(feature)] = settings.model.trim()
            it[aiThinkingKey(feature)] = settings.thinking.code
        }
    }

    /** My monthly AI budget for Gemini, in whole US dollars (SPEC §6.2). */
    /**
     * The second model (SPEC §6.1), asked once instead when the first model is busy or its answer doesn't start in
     * time; null: none. Never set: [AiFeatureSettings.DefaultSecondModel] (none since 2026-12-08); set blank: none.
     */
    val aiSecondModel: Flow<String?> = store.data.map { preferences ->
        (preferences[AiSecondModelKey] ?: AiFeatureSettings.DefaultSecondModel).trim().takeIf { it.isNotEmpty() }
    }

    suspend fun setAiSecondModel(model: String) {
        store.edit { it[AiSecondModelKey] = model.trim() }
    }

    val aiMonthlyBudgetUsd: Flow<Int> = store.data.map { (it[AiBudgetKey] ?: AiFeatureSettings.DefaultMonthlyBudgetUsd).coerceIn(0, MaxBudgetUsd) }

    suspend fun setAiMonthlyBudgetUsd(usd: Int) {
        store.edit { it[AiBudgetKey] = usd.coerceIn(0, MaxBudgetUsd) }
    }

    /** The prices costs are estimated with: mine if I changed them, else the app's ([PriceTable.Default]). */
    val aiPrices: Flow<PriceTable> = store.data.map { preferences -> preferences[AiPricesKey]?.let(PriceTable::fromJson) ?: PriceTable.Default }

    /** Whether I changed the prices. */
    val aiPricesChanged: Flow<Boolean> = store.data.map { it[AiPricesKey] != null }

    /** Saves my prices; null goes back to the app's. */
    suspend fun setAiPrices(table: PriceTable?) {
        store.edit { if (table == null) it.remove(AiPricesKey) else it[AiPricesKey] = table.toJson() }
    }

    /**
     * I marked my Gemini key as on the paid tier (a project with Cloud Billing). The API doesn't say, so I do. It goes
     * with the key, which belongs to this installation: a backup never carries it.
     */
    val aiPaidTier: Flow<Boolean> = store.data.map { it[AiPaidTierKey] == true }

    suspend fun setAiPaidTier(paid: Boolean) {
        store.edit { it[AiPaidTierKey] = paid }
    }

    /**
     * The first model whose daily limit is used up, and when it starts again: until then a question goes straight to
     * the second model (SPEC §6.1). This installation's only, like the key; null when no limit is known to be used up.
     */
    val aiDailyLimit: Flow<DailyLimitMark?> = store.data.map { preferences ->
        val model = preferences[AiDailyLimitModelKey]
        val until = preferences[AiDailyLimitUntilKey]
        if (model.isNullOrBlank() || until == null) null else DailyLimitMark(model, Instant.ofEpochMilli(until))
    }

    suspend fun setAiDailyLimit(mark: DailyLimitMark?) {
        store.edit {
            if (mark == null) {
                it.remove(AiDailyLimitModelKey)
                it.remove(AiDailyLimitUntilKey)
            } else {
                it[AiDailyLimitModelKey] = mark.model
                it[AiDailyLimitUntilKey] = mark.until.toEpochMilli()
            }
        }
    }

    /** I have read the free-tier notice (shown once, SPEC §6.1). This installation's only, like the key. */
    val aiFreeTierNoticeSeen: Flow<Boolean> = store.data.map { it[AiFreeTierNoticeKey] == true }

    suspend fun setAiFreeTierNoticeSeen() {
        store.edit { it[AiFreeTierNoticeKey] = true }
    }

    /** The order of the list in Browse, as a key of `BrowseSort` (null: the default, newest first). */
    val browseSort: Flow<String?> = store.data.map { it[BrowseSortKey] }

    suspend fun setBrowseSort(key: String) {
        store.edit { it[BrowseSortKey] = key }
    }

    companion object {
        const val DefaultDayStartHour = 4
        val LearnAheadChoices = listOf(0, 5, 10, 20)
        const val DefaultLearnAheadMinutes = 0
        private val ThemeKey = stringPreferencesKey("theme")
        private val AutoplayKey = booleanPreferencesKey("autoplay")
        private val DayStartKey = intPreferencesKey("day_start_hour")
        private val LearnAheadKey = intPreferencesKey("learn_ahead_minutes")
        private fun voiceKey(language: DeckLanguage) = stringPreferencesKey("voice_${language.code}") // e.g. voice_fr = "fr_CA"
        private val NativeLanguageKey = stringPreferencesKey("profile_native_language")
        private val AlsoPersianKey = booleanPreferencesKey("profile_also_persian")
        private val FrenchLevelKey = stringPreferencesKey("profile_french_level")
        private val EnglishLevelKey = stringPreferencesKey("profile_english_level")
        private val BrowseSortKey = stringPreferencesKey("browse_sort")
        private val GoalKindKey = stringPreferencesKey("goal_kind") // "cards" or "minutes"
        private val GoalMinutesKey = intPreferencesKey("goal_minutes")
        private val RestDayKey = booleanPreferencesKey("goal_rest_day")
        private val GoalMetDaysKey = stringSetPreferencesKey("goal_met_days")
        private val ImageMaxSideKey = intPreferencesKey("image_max_side")
        private fun speedKey(language: DeckLanguage) = intPreferencesKey("speech_speed_${language.code}") // e.g. speech_speed_fr = 85
        private val ExamDate = stringPreferencesKey("exam_date") // ISO date, e.g. "2027-06-15"
        private val InstalledLessons = stringSetPreferencesKey("installed_lessons")
        private val LastBackupAt = longPreferencesKey("last_backup_at") // epoch milliseconds
        private val AutomaticBackupsKey = booleanPreferencesKey("automatic_backups")
        private val AutomaticBackupFailedAt = longPreferencesKey("automatic_backup_failed_at") // epoch milliseconds
        private val AutomaticBackupFailureDetail = stringPreferencesKey("automatic_backup_failure")
        private val DriveAccountKey = stringPreferencesKey("drive_account") // the email address of the Google account
        private val DriveFolderKey = stringPreferencesKey("drive_folder_id")
        private val DriveConnectedAtKey = longPreferencesKey("drive_connected_at") // epoch milliseconds
        private val DriveUploadedAtKey = longPreferencesKey("drive_uploaded_at")
        private val DriveProblemKey = stringPreferencesKey("drive_problem") // a DriveProblemKind
        private val DriveProblemAtKey = longPreferencesKey("drive_problem_at")
        private val DriveProblemDetailKey = stringPreferencesKey("drive_problem_detail")
        private val DriveFolderRenewedKey = longPreferencesKey("drive_folder_renewed_at")
        private val InstallationIdKey = stringPreferencesKey("installation_id")
        private val InstallationIdPattern = Regex("[0-9a-f]{32}")
        private val AutomaticBackupAtKey = longPreferencesKey("automatic_backup_at")
        private val RestoreOfferDismissedKey = booleanPreferencesKey("restore_offer_dismissed")
        private fun aiModelKey(feature: AiFeature) = stringPreferencesKey("ai_model_${feature.code}") // e.g. ai_model_ask_ai
        private fun aiThinkingKey(feature: AiFeature) = stringPreferencesKey("ai_thinking_${feature.code}") // a ThinkingLevel code
        private val AiSecondModelKey = stringPreferencesKey("ai_second_model_gemini") // blank: none
        private val AiBudgetKey = intPreferencesKey("ai_budget_gemini_usd")
        private val AiPricesKey = stringPreferencesKey("ai_prices") // a PriceTable as JSON; absent: the app's prices
        private val AiPaidTierKey = booleanPreferencesKey("ai_gemini_paid_tier")
        private val AiFreeTierNoticeKey = booleanPreferencesKey("ai_free_tier_notice_seen")
        private val AiDailyLimitModelKey = stringPreferencesKey("ai_daily_limit_model")
        private val AiDailyLimitUntilKey = longPreferencesKey("ai_daily_limit_until") // epoch milliseconds
        private const val MaxBudgetUsd = 10_000

        /** What a disconnect forgets with the account. */
        private val DriveStatusKeys = listOf(DriveConnectedAtKey, DriveUploadedAtKey, DriveProblemKey, DriveProblemAtKey, DriveProblemDetailKey, DriveFolderRenewedKey)

        /** Settings that describe this installation, not my study: a backup leaves them out, a restore keeps them. */
        private val InstallationOnly = setOf(
            LastBackupAt.name, AutomaticBackupFailedAt.name, AutomaticBackupFailureDetail.name, DriveAccountKey.name, DriveFolderKey.name,
            InstallationIdKey.name, AutomaticBackupAtKey.name, RestoreOfferDismissedKey.name, AiPaidTierKey.name, AiFreeTierNoticeKey.name,
            AiDailyLimitModelKey.name, AiDailyLimitUntilKey.name,
        ) + DriveStatusKeys.map { it.name }

        // One store per file: DataStore refuses to open the same file twice.
        @Volatile private var store: DataStore<Preferences>? = null

        private fun storeFor(context: Context): DataStore<Preferences> = store ?: synchronized(this) {
            store ?: PreferenceDataStoreFactory.create { context.applicationContext.preferencesDataStoreFile("settings") }.also { store = it }
        }
    }
}

/** An automatic backup that failed: when, and the technical reason (shown small, for a bug report). */
data class AutomaticBackupFailure(val at: Instant, val detail: String)

/** The Google account whose Drive holds my backups ([email]), and the Drive id of the backup folder. */
data class DriveAccount(val email: String, val folderId: String)

/** What can stop the uploads to Drive until I act or until a later try works. */
enum class DriveProblemKind {
    /** Google no longer lets the app use my Drive (access removed): I must connect again. */
    Reconnect,

    /** My Google storage is full. */
    DriveFull,

    /** This copy of the app is not registered with Google, or the Drive API is off (README). */
    NotSetUp,

    /** Something else went wrong several times; the technical [DriveProblem.detail] says what. */
    Failed,
}

data class DriveProblem(val kind: DriveProblemKind, val at: Instant, val detail: String = "")

/** How the uploads to Drive go on this phone. */
data class DriveStatus(
    val connectedAt: Instant? = null,
    val lastUploadAt: Instant? = null,
    val problem: DriveProblem? = null,
    /** The app made a new backup folder because the old one was gone from Drive (null once I've read it). */
    val folderRenewedAt: Instant? = null,
)
