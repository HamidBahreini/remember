package com.yaad.app.di

import android.content.Context
import com.yaad.app.data.dao.CardDao
import com.yaad.app.data.dao.DeckConfigDao
import com.yaad.app.data.dao.DeckDao
import com.yaad.app.data.dao.MediaDao
import com.yaad.app.data.dao.NoteDao
import com.yaad.app.data.dao.NoteTypeDao
import com.yaad.app.data.dao.ReviewLogDao
import com.yaad.app.data.db.DatabaseGate
import com.yaad.app.data.db.YaadDatabase
import com.yaad.app.media.tts.AndroidTtsEngine
import com.yaad.app.media.tts.TtsEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.yaad.app.data.repositories.StudyCalendarProvider
import com.yaad.srs.StudyCalendar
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
    fun database(@ApplicationContext context: Context, clock: Clock, gate: DatabaseGate): YaadDatabase {
        gate.requireReady()
        return YaadDatabase.open(context, clock)
    }

    @Provides
    @Singleton
    fun ttsEngine(engine: AndroidTtsEngine): TtsEngine = engine

    @Provides fun deckConfigDao(database: YaadDatabase): DeckConfigDao = database.deckConfigDao()
    @Provides fun deckDao(database: YaadDatabase): DeckDao = database.deckDao()
    @Provides fun noteTypeDao(database: YaadDatabase): NoteTypeDao = database.noteTypeDao()
    @Provides fun noteDao(database: YaadDatabase): NoteDao = database.noteDao()
    @Provides fun cardDao(database: YaadDatabase): CardDao = database.cardDao()
    @Provides fun reviewLogDao(database: YaadDatabase): ReviewLogDao = database.reviewLogDao()
    @Provides fun mediaDao(database: YaadDatabase): MediaDao = database.mediaDao()
}
