package io.github.hamidbahreini.remember.data.db

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.srs.NewCardOrder
import java.time.Clock

/**
 * The presets and decks a new database starts with (SPEC §4):
 * "Français" with 15 new cards a day and "English" with 5. I can change every value in the app.
 */
enum class StarterPreset(val presetName: String, val language: DeckLanguage, val newPerDay: Int, val newCardOrder: NewCardOrder) {
    /** New cards come in the order they were added, so that frequent words are learned first. */
    French("Français", DeckLanguage.French, newPerDay = 15, newCardOrder = NewCardOrder.Added),
    English("English", DeckLanguage.English, newPerDay = 5, newCardOrder = NewCardOrder.Added);

    fun toConfig(): DeckConfigEntity = DeckConfigEntity(name = presetName, newPerDay = newPerDay, newCardOrder = newCardOrder)
}

/**
 * Writes the starter presets and decks when the database file is created.
 *
 * Room runs this once, inside the transaction that creates the tables, so a database either
 * has its starter content or does not exist. Decks I delete later are not created again.
 *
 * The SQL names the columns of `deck_config` and `deck` by hand. If a migration adds a column
 * without a default value, this must be updated too; `StarterContentTest` fails if it is forgotten.
 */
class StarterContent(private val clock: Clock) : RoomDatabase.Callback() {

    override fun onCreate(db: SupportSQLiteDatabase) {
        val converters = Converters()
        val createdAt = converters.instantToMillis(clock.instant())

        for (preset in StarterPreset.entries) {
            val config = preset.toConfig()
            db.execSQL(
                """
                INSERT INTO deck_config (name, newPerDay, reviewsPerDay, desiredRetention, learningSteps, relearningSteps,
                    maxIntervalDays, fuzz, burySiblings, leechThreshold, leechSuspend, newCardOrder, fsrsParams)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    config.name,
                    config.newPerDay,
                    config.reviewsPerDay,
                    config.desiredRetention,
                    converters.stepsToJson(config.learningSteps),
                    converters.stepsToJson(config.relearningSteps),
                    config.maxIntervalDays,
                    if (config.fuzz) 1 else 0,
                    if (config.burySiblings) 1 else 0,
                    config.leechThreshold,
                    if (config.leechSuspend) 1 else 0,
                    converters.newCardOrderToCode(config.newCardOrder),
                    converters.doublesToJson(config.fsrsParams),
                ),
            )
            db.execSQL(
                """
                INSERT INTO deck (name, language, configId, description, createdAt)
                VALUES (?, ?, (SELECT id FROM deck_config WHERE name = ?), '', ?)
                """.trimIndent(),
                arrayOf<Any?>(preset.presetName, converters.deckLanguageToCode(preset.language), preset.presetName, createdAt),
            )
        }
    }
}
