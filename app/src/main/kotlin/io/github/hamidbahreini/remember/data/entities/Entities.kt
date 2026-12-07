package io.github.hamidbahreini.remember.data.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.NewCardOrder
import io.github.hamidbahreini.remember.srs.Rating
import java.time.Duration
import java.time.Instant

// The study-core tables of SPEC §4. The other tables are added in their own phases, each with a Migration
// (the AI tables of version 4 are in AiEntities.kt).
//
// Before changing anything here, read CLAUDE.md rule 1: every schema change needs a Migration,
// a migration test and a version bump in RememberDatabase.

/** A named set of study options (a "preset") that one or more decks use. */
@Entity(tableName = "deck_config", indices = [Index(value = ["name"], unique = true)])
data class DeckConfigEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val newPerDay: Int = 15,
    val reviewsPerDay: Int = 200,
    val desiredRetention: Double = 0.90,
    val learningSteps: List<Duration> = listOf(Duration.ofMinutes(1), Duration.ofMinutes(10)),
    val relearningSteps: List<Duration> = listOf(Duration.ofMinutes(10)),
    val maxIntervalDays: Int = 36500,
    val fuzz: Boolean = true,
    val burySiblings: Boolean = true,
    val leechThreshold: Int = 8,
    val leechSuspend: Boolean = false,
    val newCardOrder: NewCardOrder = NewCardOrder.Added,
    /** When a deck with sub-decks is studied, its new cards take turns between them (SPEC §5.2). Added in version 3. */
    @ColumnInfo(defaultValue = "1") val mixSubDecks: Boolean = true,
    /** FSRS model weights from the optimizer; null means the defaults. */
    val fsrsParams: List<Double>? = null,
)

/** A deck. Sub-decks are written with "::" in the name, for example "Français::Vocab". */
@Entity(
    tableName = "deck",
    indices = [Index(value = ["name"], unique = true), Index("configId")],
    foreignKeys = [
        ForeignKey(entity = DeckConfigEntity::class, parentColumns = ["id"], childColumns = ["configId"], onDelete = ForeignKey.RESTRICT),
    ],
)
data class DeckEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val language: DeckLanguage,
    val configId: Long,
    val description: String = "",
    val createdAt: Instant,
)

/**
 * A kind of note: its fields and the cards it makes.
 *
 * @property builtInKey set for the note types that come with the app (null for my own types)
 * @property builtInVersion lets the app update a built-in type when a newer version ships
 */
@Entity(
    tableName = "note_type",
    indices = [Index(value = ["name"], unique = true), Index(value = ["builtInKey"], unique = true)],
)
data class NoteTypeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: NoteTypeKind = NoteTypeKind.Standard,
    val fields: List<FieldDef>,
    val templates: List<CardTemplate>,
    val css: String = "",
    val builtInKey: String? = null,
    val builtInVersion: Int = 0,
)

/**
 * One thing to learn, for example a word with its meaning, picture and audio. It makes one or more cards.
 *
 * @property guid a random id that never changes; it identifies the note in exports and imports
 * @property fields field name → content
 * @property tags see [Tags] for the stored form
 */
@Entity(
    tableName = "note",
    indices = [Index(value = ["guid"], unique = true), Index("noteTypeId")],
    foreignKeys = [
        ForeignKey(entity = NoteTypeEntity::class, parentColumns = ["id"], childColumns = ["noteTypeId"], onDelete = ForeignKey.RESTRICT),
    ],
)
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val guid: String,
    val noteTypeId: Long,
    @ColumnInfo(name = "fieldsJson") val fields: Map<String, String>,
    val tags: String = "",
    val source: NoteSource = NoteSource.Manual,
    val createdAt: Instant,
    val updatedAt: Instant,
)

/** The content of a note after one save. The list of versions is the note's history. */
@Entity(
    tableName = "note_version",
    indices = [Index("noteId")],
    foreignKeys = [
        ForeignKey(entity = NoteEntity::class, parentColumns = ["id"], childColumns = ["noteId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class NoteVersionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    @ColumnInfo(name = "fieldsJson") val fields: Map<String, String>,
    val changedBy: ChangedBy,
    val at: Instant,
    /** The AI model the change's text came from, when [changedBy] is [ChangedBy.Ai]; for example "Save to card" in Ask AI. Added in version 4. */
    val aiModel: String? = null,
)

/**
 * One card of a note, with its schedule.
 *
 * @property ord which card of the note this is: the template's `ord`, or the cloze number minus 1
 * @property flag 0 = no flag, 1–4 = a colour
 */
@Entity(
    tableName = "card",
    indices = [Index(value = ["noteId", "ord"], unique = true), Index(value = ["deckId", "state", "due"])],
    foreignKeys = [
        ForeignKey(entity = NoteEntity::class, parentColumns = ["id"], childColumns = ["noteId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = DeckEntity::class, parentColumns = ["id"], childColumns = ["deckId"], onDelete = ForeignKey.RESTRICT),
    ],
)
data class CardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val ord: Int,
    val deckId: Long,
    val state: CardState = CardState.New,
    val step: Int? = 0,
    val due: Instant,
    val stability: Double? = null,
    val difficulty: Double? = null,
    val lastReview: Instant? = null,
    val reps: Int = 0,
    val lapses: Int = 0,
    val suspended: Boolean = false,
    val buriedUntil: Instant? = null,
    val flag: Int = 0,
)

/**
 * One answer I gave. The history stays when its card is deleted ([cardId] becomes null),
 * so that statistics and the streak don't change afterwards.
 */
@Entity(
    tableName = "review_log",
    indices = [Index("cardId"), Index("reviewedAt")],
    foreignKeys = [
        ForeignKey(entity = CardEntity::class, parentColumns = ["id"], childColumns = ["cardId"], onDelete = ForeignKey.SET_NULL),
    ],
)
data class ReviewLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long?,
    val rating: Rating,
    val reviewedAt: Instant,
    val durationMs: Long,
    val stateBefore: CardState,
    val stabilityAfter: Double,
    val difficultyAfter: Double,
    val scheduledDays: Int,
)

/** An image or audio file in the app's media folder. Notes refer to it by [fileName]. */
@Entity(
    tableName = "media",
    indices = [Index(value = ["fileName"], unique = true), Index(value = ["sha256"], unique = true)],
)
data class MediaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val sha256: String,
    val mime: String,
    val width: Int? = null,
    val height: Int? = null,
    val origin: MediaOrigin,
    val aiModel: String? = null,
    val aiPrompt: String? = null,
    val createdAt: Instant,
)
