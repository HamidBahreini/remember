package io.github.hamidbahreini.remember.di

import android.content.Context
import io.github.hamidbahreini.remember.data.dao.CardDao
import io.github.hamidbahreini.remember.data.dao.DeckConfigDao
import io.github.hamidbahreini.remember.data.dao.DeckDao
import io.github.hamidbahreini.remember.data.dao.MediaDao
import io.github.hamidbahreini.remember.data.dao.NoteDao
import io.github.hamidbahreini.remember.data.dao.NoteTypeDao
import io.github.hamidbahreini.remember.data.dao.ReviewLogDao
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
import io.github.hamidbahreini.remember.data.repositories.StudyCalendarProvider
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.time.Clock
import java.time.ZoneId
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    /** The clock the app reads the time from. Tests replace it with a fixed one. */
    @Provides
    @Singleton
    fun clock(): Clock = Clock.systemUTC()

    /** The study day starts at 4:00 in the phone's time zone. The hour becomes a setting in task 1.16. */
    @Provides
    @Singleton
    fun studyCalendarProvider(): StudyCalendarProvider = StudyCalendarProvider { StudyCalendar(ZoneId.systemDefault(), dayStartHour = 4) }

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
}
