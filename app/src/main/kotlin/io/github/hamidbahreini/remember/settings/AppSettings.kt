package io.github.hamidbahreini.remember.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.media.ImageImport
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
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

    /** The order of the list in Browse, as a key of `BrowseSort` (null: the default, newest first). */
    val browseSort: Flow<String?> = store.data.map { it[BrowseSortKey] }

    suspend fun setBrowseSort(key: String) {
        store.edit { it[BrowseSortKey] = key }
    }

    companion object {
        private val BrowseSortKey = stringPreferencesKey("browse_sort")
        private val ImageMaxSideKey = intPreferencesKey("image_max_side")
        private fun speedKey(language: DeckLanguage) = intPreferencesKey("speech_speed_${language.code}") // e.g. speech_speed_fr = 85
        private val ExamDate = stringPreferencesKey("exam_date") // ISO date, e.g. "2027-06-15"
        private val InstalledLessons = stringSetPreferencesKey("installed_lessons")

        // One store per file: DataStore refuses to open the same file twice.
        @Volatile private var store: DataStore<Preferences>? = null

        private fun storeFor(context: Context): DataStore<Preferences> = store ?: synchronized(this) {
            store ?: PreferenceDataStoreFactory.create { context.applicationContext.preferencesDataStoreFile("settings") }.also { store = it }
        }
    }
}
