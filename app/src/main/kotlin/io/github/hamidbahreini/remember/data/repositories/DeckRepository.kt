package io.github.hamidbahreini.remember.data.repositories

import androidx.room.withTransaction
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

/** The deck name is empty, or a part between "::" is empty. */
class InvalidDeckNameException(name: String) : IllegalArgumentException("Not a valid deck name: '$name'")

/** Another deck or preset already has this name. */
class NameTakenException(name: String) : IllegalArgumentException("The name '$name' is already used")

/** A value of a preset is outside its allowed range. [field] names the value, for the message on screen. */
class InvalidPresetException(val field: String, message: String) : IllegalArgumentException(message)

/** The deck (or one of its sub-decks) still holds cards, so it can't be deleted yet. */
class DeckNotEmptyException(name: String, val cards: Int) : IllegalStateException("Deck '$name' still holds $cards cards")

/** What deleting a deck removes (or would remove): its sub-decks, its cards, and the notes left without a card. */
data class DeckDeletion(val subDecks: Int, val cards: Int, val notes: Int)

/** Decks and their presets (the study options a deck uses). */
@Singleton
class DeckRepository @Inject constructor(
    private val database: RememberDatabase,
    private val clock: Clock,
) {
    private val decks get() = database.deckDao()
    private val presets get() = database.deckConfigDao()

    fun observeDecks(): Flow<List<DeckEntity>> = decks.observeAll()

    fun observePresets(): Flow<List<DeckConfigEntity>> = presets.observeAll()

    /** Whether the app holds study of mine; not on a new installation, which has only the built-in lessons. */
    fun observeHoldsMyStudy(): Flow<Boolean> = database.noteDao().observeHoldsMyStudy()

    suspend fun preset(id: Long): DeckConfigEntity? = presets.byId(id)

    /** The decks that study with this preset. A change to the preset changes all of them. */
    suspend fun decksUsingPreset(presetId: Long): List<DeckEntity> = decks.usingConfig(presetId)

    /**
     * Creates a deck that uses the preset [presetId] and returns its id.
     * Sub-decks are written with "::", for example "Français::Vocab".
     */
    suspend fun createDeck(name: String, language: DeckLanguage, presetId: Long, description: String = ""): Long {
        val cleanName = cleanDeckName(name)
        return database.withTransaction {
            // "english" next to "English" would only confuse me, so capital letters make no difference here.
            if (decks.all().any { it.name.equals(cleanName, ignoreCase = true) }) throw NameTakenException(cleanName)
            requireNotNull(presets.byId(presetId)) { "Preset $presetId does not exist" }
            decks.insert(
                DeckEntity(
                    name = cleanName,
                    language = language,
                    configId = presetId,
                    description = description.trim(),
                    createdAt = clock.instant().truncatedTo(ChronoUnit.MILLIS),
                ),
            )
        }
    }

    suspend fun deck(id: Long): DeckEntity? = decks.byId(id)

    /**
     * Gives a deck a new name. Its sub-decks move with it: renaming "Français" to "French"
     * turns "Français::Verbes" into "French::Verbes".
     */
    suspend fun renameDeck(deckId: Long, newName: String) {
        val cleanName = cleanDeckName(newName)
        database.withTransaction {
            val deck = requireNotNull(decks.byId(deckId)) { "Deck $deckId does not exist" }
            val family = withSubDecks(deck)
            val renamed = family.map { it.copy(name = cleanName + it.name.removePrefix(deck.name)) }
            val others = decks.all().filter { other -> family.none { it.id == other.id } }.map { it.name.lowercase() }.toSet()
            renamed.firstOrNull { it.name.lowercase() in others }?.let { throw NameTakenException(it.name) }
            // Two steps, because the names are unique: "A" → "A::B" would briefly clash with its own sub-deck "A::B".
            decks.updateAll(family.map { it.copy(name = "\u0000renaming-${it.id}") })
            decks.updateAll(renamed)
        }
    }

    /** Stores the introduction of a deck (see `DeckIntro`), shown before studying. */
    suspend fun setDescription(deckId: Long, description: String) = database.withTransaction {
        val deck = requireNotNull(decks.byId(deckId)) { "Deck $deckId does not exist" }
        decks.update(deck.copy(description = description.trim()))
    }

    suspend fun deckByName(name: String): DeckEntity? = decks.all().firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** Lets a deck study with another preset. */
    suspend fun setPreset(deckId: Long, presetId: Long) = database.withTransaction {
        val deck = requireNotNull(decks.byId(deckId)) { "Deck $deckId does not exist" }
        requireNotNull(presets.byId(presetId)) { "Preset $presetId does not exist" }
        decks.update(deck.copy(configId = presetId))
    }

    /** What deleting a deck would remove, for the confirmation question. */
    suspend fun deletionPreview(deckId: Long): DeckDeletion = database.withTransaction {
        val deck = requireNotNull(decks.byId(deckId)) { "Deck $deckId does not exist" }
        val ids = withSubDecks(deck).map { it.id }
        DeckDeletion(subDecks = ids.size - 1, cards = database.cardDao().countInDecks(ids), notes = database.noteDao().countOnlyInDecks(ids))
    }

    /**
     * Deletes a deck with its sub-decks. Presets stay.
     *
     * Until backups exist (Phase 2) only a deck without cards may be deleted, so nothing can be lost
     * by one wrong tap: with cards in the deck or its sub-decks this throws [DeckNotEmptyException].
     *
     * [withCards] = true also deletes the cards; a note goes too when it has no card left in another
     * deck, and the review history stays (it feeds the statistics). No screen uses this before Phase 2.
     */
    suspend fun deleteDeck(deckId: Long, withCards: Boolean = false): DeckDeletion = database.withTransaction {
        val deck = requireNotNull(decks.byId(deckId)) { "Deck $deckId does not exist" }
        val ids = withSubDecks(deck).map { it.id }
        val cardCount = database.cardDao().countInDecks(ids)
        if (cardCount > 0 && !withCards) throw DeckNotEmptyException(deck.name, cardCount)
        val noteCount = database.noteDao().deleteOnlyInDecks(ids) // their cards are deleted with them
        database.cardDao().deleteInDecks(ids) // cards of notes that also have a card in another deck
        decks.deleteByIds(ids)
        DeckDeletion(subDecks = ids.size - 1, cards = cardCount, notes = noteCount)
    }

    private suspend fun withSubDecks(deck: DeckEntity): List<DeckEntity> =
        decks.all().filter { it.id == deck.id || it.name.startsWith(deck.name + "::") }

    /** Stores changed values of a preset, for example another number of new cards per day. */
    suspend fun updatePreset(preset: DeckConfigEntity) {
        val checked = validated(preset)
        database.withTransaction {
            requireNotNull(presets.byId(checked.id)) { "Preset ${checked.id} does not exist" }
            val sameName = presets.byName(checked.name)
            if (sameName != null && sameName.id != checked.id) throw NameTakenException(checked.name)
            presets.update(checked)
        }
    }

    /** Creates a new preset (for example a copy of another one with a new name) and returns its id. */
    suspend fun createPreset(preset: DeckConfigEntity): Long {
        val checked = validated(preset).copy(id = 0)
        return database.withTransaction {
            if (presets.byName(checked.name) != null) throw NameTakenException(checked.name)
            presets.insert(checked)
        }
    }

    private fun cleanDeckName(name: String): String {
        val parts = name.split("::").map { it.trim() }
        if (parts.any { it.isEmpty() }) throw InvalidDeckNameException(name)
        return parts.joinToString("::")
    }

    private fun validated(preset: DeckConfigEntity): DeckConfigEntity {
        val name = preset.name.trim()
        fun check(field: String, ok: Boolean, message: String) {
            if (!ok) throw InvalidPresetException(field, message)
        }
        check("name", name.isNotEmpty(), "A preset needs a name")
        check("newPerDay", preset.newPerDay in 0..MaxCardsPerDay, "New cards per day must be between 0 and $MaxCardsPerDay")
        check("reviewsPerDay", preset.reviewsPerDay in 0..MaxCardsPerDay, "Reviews per day must be between 0 and $MaxCardsPerDay")
        check("desiredRetention", preset.desiredRetention in MinRetention..MaxRetention, "Desired retention must be between $MinRetention and $MaxRetention")
        check("maxIntervalDays", preset.maxIntervalDays in 1..MaxIntervalDays, "The longest interval must be between 1 and $MaxIntervalDays days")
        check("leechThreshold", preset.leechThreshold in 1..99, "The leech threshold must be between 1 and 99")
        check("steps", (preset.learningSteps + preset.relearningSteps).all { !it.isNegative && !it.isZero }, "A step must be longer than zero")
        // The study engine has the final word on what it accepts (for example the FSRS weights).
        try {
            preset.toStudyOptions()
            preset.toFsrsConfig()
        } catch (e: IllegalArgumentException) {
            throw InvalidPresetException("fsrs", e.message ?: "The study engine rejects these values")
        }
        return preset.copy(name = name)
    }

    companion object {
        const val MaxCardsPerDay = 9999
        const val MaxIntervalDays = 36500

        // Outside this range FSRS gives either far too many reviews or forgets too much.
        const val MinRetention = 0.70
        const val MaxRetention = 0.99
    }
}
