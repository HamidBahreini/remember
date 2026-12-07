package io.github.hamidbahreini.remember.data.db

import androidx.room.TypeConverter
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.data.entities.CardTemplate
import io.github.hamidbahreini.remember.data.entities.ChatContext
import io.github.hamidbahreini.remember.data.entities.ChatRole
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.entities.NoteSource
import io.github.hamidbahreini.remember.data.entities.NoteTypeKind
import io.github.hamidbahreini.remember.data.entities.codedValueOf
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.NewCardOrder
import io.github.hamidbahreini.remember.srs.Rating
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant

/**
 * How values are written to database columns.
 *
 * These formats are part of the stored data. Changing one changes how existing rows are read,
 * so it needs a Migration like any other schema change.
 */
class Converters {

    // Moments are stored as milliseconds since 1970-01-01 UTC.
    @TypeConverter fun instantToMillis(value: Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun millisToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

    // Steps are stored as a JSON list of seconds, for example [60,600].
    @TypeConverter fun stepsToJson(value: List<Duration>): String = json.encodeToString(value.map { it.seconds })
    @TypeConverter fun jsonToSteps(value: String): List<Duration> = json.decodeFromString<List<Long>>(value).map(Duration::ofSeconds)

    @TypeConverter fun doublesToJson(value: List<Double>?): String? = value?.let { json.encodeToString(it) }
    @TypeConverter fun jsonToDoubles(value: String?): List<Double>? = value?.let { json.decodeFromString(it) }

    @TypeConverter fun fieldDefsToJson(value: List<FieldDef>): String = json.encodeToString(value)
    @TypeConverter fun jsonToFieldDefs(value: String): List<FieldDef> = json.decodeFromString(value)

    @TypeConverter fun templatesToJson(value: List<CardTemplate>): String = json.encodeToString(value)
    @TypeConverter fun jsonToTemplates(value: String): List<CardTemplate> = json.decodeFromString(value)

    @TypeConverter fun fieldsToJson(value: Map<String, String>): String = json.encodeToString(value)
    @TypeConverter fun jsonToFields(value: String): Map<String, String> = json.decodeFromString(value)

    // Enums are stored by a fixed code, never by their name in code.
    @TypeConverter fun cardStateToId(value: CardState): Int = value.id
    @TypeConverter fun idToCardState(value: Int): CardState = CardState.fromId(value)

    @TypeConverter fun ratingToValue(value: Rating): Int = value.value
    @TypeConverter fun valueToRating(value: Int): Rating = Rating.fromValue(value)

    @TypeConverter fun newCardOrderToCode(value: NewCardOrder): String = when (value) {
        NewCardOrder.Added -> "added"
        NewCardOrder.Random -> "random"
    }

    @TypeConverter fun codeToNewCardOrder(value: String): NewCardOrder = when (value) {
        "added" -> NewCardOrder.Added
        "random" -> NewCardOrder.Random
        else -> throw IllegalArgumentException("Unknown new-card order in the database: '$value'")
    }

    @TypeConverter fun deckLanguageToCode(value: DeckLanguage): String = value.code
    @TypeConverter fun codeToDeckLanguage(value: String): DeckLanguage = codedValueOf(value)

    @TypeConverter fun noteTypeKindToCode(value: NoteTypeKind): String = value.code
    @TypeConverter fun codeToNoteTypeKind(value: String): NoteTypeKind = codedValueOf(value)

    @TypeConverter fun noteSourceToCode(value: NoteSource): String = value.code
    @TypeConverter fun codeToNoteSource(value: String): NoteSource = codedValueOf(value)

    @TypeConverter fun changedByToCode(value: ChangedBy): String = value.code
    @TypeConverter fun codeToChangedBy(value: String): ChangedBy = codedValueOf(value)

    @TypeConverter fun mediaOriginToCode(value: MediaOrigin): String = value.code
    @TypeConverter fun codeToMediaOrigin(value: String): MediaOrigin = codedValueOf(value)

    @TypeConverter fun aiProviderToCode(value: AiProvider): String = value.code
    @TypeConverter fun codeToAiProvider(value: String): AiProvider = codedValueOf(value)

    @TypeConverter fun aiFeatureToCode(value: AiFeature): String = value.code
    @TypeConverter fun codeToAiFeature(value: String): AiFeature = codedValueOf(value)

    @TypeConverter fun chatRoleToCode(value: ChatRole): String = value.code
    @TypeConverter fun codeToChatRole(value: String): ChatRole = codedValueOf(value)

    @TypeConverter fun aiOutcomeToCode(value: AiOutcome): String = value.code
    @TypeConverter fun codeToAiOutcome(value: String): AiOutcome = codedValueOf(value)

    @TypeConverter fun chatContextToCode(value: ChatContext): String = value.code
    @TypeConverter fun codeToChatContext(value: String): ChatContext = codedValueOf(value)

    companion object {
        /** Unknown keys are ignored, so a newer app can add optional keys to the JSON columns. */
        val json: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
