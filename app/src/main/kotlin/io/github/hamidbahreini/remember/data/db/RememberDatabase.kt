package io.github.hamidbahreini.remember.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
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
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.ChatMessageEntity
import io.github.hamidbahreini.remember.data.entities.ChatThreadEntity
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.MediaEntity
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.data.entities.PromptOverrideEntity
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import io.github.hamidbahreini.remember.data.entities.UsageRecordEntity
import java.time.Clock

/**
 * The app's database: all of my cards and my review history.
 *
 * Rules (CLAUDE.md rule 1, "never lose my data"):
 * - A change to an entity needs a higher [Version], a [Migration] in [Migrations] and a migration test.
 * - The schema files in `app/schemas` are committed.
 * - Destructive migration is never allowed. A test fails the build if it is ever used.
 */
@Database(
    entities = [
        DeckConfigEntity::class,
        DeckEntity::class,
        NoteTypeEntity::class,
        NoteEntity::class,
        NoteVersionEntity::class,
        CardEntity::class,
        ReviewLogEntity::class,
        MediaEntity::class,
        UsageRecordEntity::class,
        ChatThreadEntity::class,
        ChatMessageEntity::class,
        PromptOverrideEntity::class,
    ],
    version = RememberDatabase.Version,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class RememberDatabase : RoomDatabase() {
    abstract fun deckConfigDao(): DeckConfigDao
    abstract fun deckDao(): DeckDao
    abstract fun noteTypeDao(): NoteTypeDao
    abstract fun noteDao(): NoteDao
    abstract fun cardDao(): CardDao
    abstract fun reviewLogDao(): ReviewLogDao
    abstract fun mediaDao(): MediaDao
    abstract fun chatDao(): ChatDao
    abstract fun usageDao(): UsageDao
    abstract fun promptOverrideDao(): PromptOverrideDao

    companion object {
        const val Version = 4
        const val FileName = "remember.db"

        /**
         * Opens the database file of the app. Only [DatabaseGate] may allow this: it first makes
         * the safety copy that an upgrade of an older file needs.
         */
        fun open(context: Context, clock: Clock, fileName: String = FileName): RememberDatabase {
            return Room.databaseBuilder(context, RememberDatabase::class.java, fileName)
                .addMigrations(*Migrations.All)
                .addCallback(StarterContent(clock))
                .build()
        }
    }
}

/** All migrations, oldest first. */
object Migrations {
    val All: Array<Migration> = arrayOf(Migration1To2, Migration2To3, Migration3To4)
}
