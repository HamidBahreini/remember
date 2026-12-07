package io.github.hamidbahreini.remember.di

import android.content.Context
import io.github.hamidbahreini.remember.data.backup.BackupSchedule
import io.github.hamidbahreini.remember.data.backup.WorkManagerBackupSchedule
import io.github.hamidbahreini.remember.data.dao.CardDao
import io.github.hamidbahreini.remember.data.dao.ChatDao
import io.github.hamidbahreini.remember.data.dao.DeckConfigDao
import io.github.hamidbahreini.remember.data.dao.DeckDao
import io.github.hamidbahreini.remember.data.dao.MediaDao
import io.github.hamidbahreini.remember.data.dao.NoteDao
import io.github.hamidbahreini.remember.data.dao.NoteTypeDao
import io.github.hamidbahreini.remember.data.dao.PromptOverrideDao
import io.github.hamidbahreini.remember.data.dao.ReviewLogDao
import io.github.hamidbahreini.remember.data.dao.UsageDao
import io.github.hamidbahreini.remember.data.db.DatabaseGate
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.media.sound.AndroidSoundPlayer
import io.github.hamidbahreini.remember.media.sound.AndroidVoiceRecorder
import io.github.hamidbahreini.remember.media.sound.SoundPlayer
import io.github.hamidbahreini.remember.media.sound.VoiceRecorder
import io.github.hamidbahreini.remember.media.tts.AndroidTtsEngine
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.hamidbahreini.remember.data.repositories.AssetLessonMedia
import io.github.hamidbahreini.remember.data.repositories.LessonMedia
import io.github.hamidbahreini.remember.data.repositories.StudyCalendarProvider
import io.github.hamidbahreini.remember.settings.SettingsStudyCalendar
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    /** The clock the app reads the time from. Tests replace it with a fixed one. */
    @Provides
    @Singleton
    fun clock(): Clock = Clock.systemUTC()

    @Provides
    @Singleton
    fun studyCalendarProvider(calendar: SettingsStudyCalendar): StudyCalendarProvider = calendar

    @Provides
    @Singleton
    fun lessonMedia(media: AssetLessonMedia): LessonMedia = media

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context, clock: Clock, gate: DatabaseGate): RememberDatabase {
        gate.requireReady()
        return RememberDatabase.open(context, clock)
    }

    @Provides
    @Singleton
    fun ttsEngine(engine: AndroidTtsEngine): TtsEngine = engine

    @Provides
    @Singleton
    fun backupSchedule(schedule: WorkManagerBackupSchedule): BackupSchedule = schedule

    @Provides
    @Singleton
    fun soundPlayer(player: AndroidSoundPlayer): SoundPlayer = player

    @Provides
    @Singleton
    fun voiceRecorder(recorder: AndroidVoiceRecorder): VoiceRecorder = recorder

    @Provides fun deckConfigDao(database: RememberDatabase): DeckConfigDao = database.deckConfigDao()
    @Provides fun deckDao(database: RememberDatabase): DeckDao = database.deckDao()
    @Provides fun noteTypeDao(database: RememberDatabase): NoteTypeDao = database.noteTypeDao()
    @Provides fun noteDao(database: RememberDatabase): NoteDao = database.noteDao()
    @Provides fun cardDao(database: RememberDatabase): CardDao = database.cardDao()
    @Provides fun reviewLogDao(database: RememberDatabase): ReviewLogDao = database.reviewLogDao()
    @Provides fun mediaDao(database: RememberDatabase): MediaDao = database.mediaDao()
    @Provides fun chatDao(database: RememberDatabase): ChatDao = database.chatDao()
    @Provides fun usageDao(database: RememberDatabase): UsageDao = database.usageDao()
    @Provides fun promptOverrideDao(database: RememberDatabase): PromptOverrideDao = database.promptOverrideDao()
}
