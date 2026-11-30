package com.yaad.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import com.yaad.app.data.dao.CardDao
import com.yaad.app.data.dao.DeckConfigDao
import com.yaad.app.data.dao.DeckDao
import com.yaad.app.data.dao.MediaDao
import com.yaad.app.data.dao.NoteDao
import com.yaad.app.data.dao.NoteTypeDao
import com.yaad.app.data.dao.ReviewLogDao
import com.yaad.app.data.entities.CardEntity
import com.yaad.app.data.entities.DeckConfigEntity
import com.yaad.app.data.entities.DeckEntity
import com.yaad.app.data.entities.MediaEntity
import com.yaad.app.data.entities.NoteEntity
import com.yaad.app.data.entities.NoteTypeEntity
import com.yaad.app.data.entities.NoteVersionEntity
import com.yaad.app.data.entities.ReviewLogEntity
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
    ],
    version = YaadDatabase.Version,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class YaadDatabase : RoomDatabase() {
    abstract fun deckConfigDao(): DeckConfigDao
    abstract fun deckDao(): DeckDao
    abstract fun noteTypeDao(): NoteTypeDao
    abstract fun noteDao(): NoteDao
    abstract fun cardDao(): CardDao
    abstract fun reviewLogDao(): ReviewLogDao
    abstract fun mediaDao(): MediaDao

    companion object {
        const val Version = 1
        const val FileName = "yaad.db"

        /**
         * Opens the database file of the app. Only [DatabaseGate] may allow this: it first makes
         * the safety copy that an upgrade of an older file needs.
         */
        fun open(context: Context, clock: Clock, fileName: String = FileName): YaadDatabase {
            return Room.databaseBuilder(context, YaadDatabase::class.java, fileName)
                .addMigrations(*Migrations.All)
                .addCallback(StarterContent(clock))
                .build()
        }
    }
}

/** All migrations, oldest first. Version 1 is the first schema, so there are none yet. */
object Migrations {
    val All: Array<Migration> = arrayOf()
}
