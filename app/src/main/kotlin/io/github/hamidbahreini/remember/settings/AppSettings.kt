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
 * API keys never go here: they get their own, encrypted file in Phase 3.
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

    suspend fun setDriveAccount(account: DriveAccount?) {
        store.edit { preferences ->
            if (account == null) {
                preferences.remove(DriveAccountKey)
                preferences.remove(DriveFolderKey)
            } else {
                preferences[DriveAccountKey] = account.email
                preferences[DriveFolderKey] = account.folderId
            }
        }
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

        /** Settings that describe this installation, not my study: a backup leaves them out, a restore keeps them. */
        private val InstallationOnly = setOf(
            LastBackupAt.name, AutomaticBackupFailedAt.name, AutomaticBackupFailureDetail.name, DriveAccountKey.name, DriveFolderKey.name,
        )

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
