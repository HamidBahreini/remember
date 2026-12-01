package io.github.hamidbahreini.remember.data.entities

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * An enum that is stored in the database by a fixed [code].
 * Renaming or reordering the constants in code never changes the stored data.
 */
interface Coded {
    val code: String
}

/** Returns the constant of [E] with this [code]; fails loudly on a code the app does not know. */
inline fun <reified E> codedValueOf(code: String): E where E : Enum<E>, E : Coded =
    enumValues<E>().firstOrNull { it.code == code }
        ?: throw IllegalArgumentException("Unknown ${E::class.simpleName} code in the database: '$code'")

/** The language a deck teaches. Used for statistics, the default speech language and AI prompts. */
enum class DeckLanguage(override val code: String, val ttsLocale: String) : Coded {
    French("fr", "fr_FR"),
    English("en", "en_US"),

    /** No language is known, so the phone's default voice reads the cards ("und" = undetermined). */
    Other("other", "und"),
}

/** How a note type makes cards: one per enabled template, or one per cloze number in the text. */
enum class NoteTypeKind(override val code: String) : Coded {
    Standard("standard"),
    Cloze("cloze"),
}

/** Where a note came from. */
enum class NoteSource(override val code: String) : Coded {
    Manual("manual"),
    Ai("ai"),
    Import("import"),
}

/** Who made a change to a note. */
enum class ChangedBy(override val code: String) : Coded {
    User("user"),
    Ai("ai"),
    Import("import"),
}

/** Where a media file came from. */
enum class MediaOrigin(override val code: String) : Coded {
    Camera("camera"),
    Gallery("gallery"),
    Ai("ai"),
    Import("import"),
    Tts("tts"),
    Recording("recording"),

    /** Pasted, for example a picture copied in a browser. */
    Clipboard("clipboard"),
}

/**
 * The writing direction of a field: French and English are left-to-right, Persian is right-to-left.
 * [Auto] follows the text itself, for fields that hold either (for example a situation in Persian or English).
 */
@Serializable
enum class FieldDirection {
    @SerialName("ltr")
    Ltr,

    @SerialName("rtl")
    Rtl,

    @SerialName("auto")
    Auto,
}

/** What a field holds. Image and audio fields hold the file name of a media file. */
@Serializable
enum class FieldKind {
    @SerialName("text")
    Text,

    @SerialName("image")
    Image,

    @SerialName("audio")
    Audio,
}

/** One field of a note type, for example "Word" or "MeaningFa". */
@Serializable
data class FieldDef(
    val name: String,
    val dir: FieldDirection = FieldDirection.Ltr,
    val kind: FieldKind = FieldKind.Text,
)

/**
 * One card layout of a note type: what the front and the back show (HTML with `{{Field}}` placeholders).
 * A template that is not [enabled] makes no cards.
 */
@Serializable
data class CardTemplate(
    val ord: Int,
    val name: String,
    val front: String,
    val back: String,
    val enabled: Boolean = true,
)

/** A card's flag: a colour I give it, for example to find it again later. Stored as [number]; 0 means none. */
enum class CardFlag(val number: Int) {
    Red(1),
    Orange(2),
    Green(3),
    Blue(4),
    ;

    companion object {
        fun of(number: Int): CardFlag? = entries.firstOrNull { it.number == number }
    }
}

/**
 * Tags are stored as one text with a space around every tag (" leech verb "), or "" for none.
 * A tag can then be found with `LIKE '% leech %'`. Tags can't contain spaces.
 */
object Tags {
    fun encode(tags: Collection<String>): String {
        val clean = tags.map { it.trim().replace(Regex("\\s+"), "_") }.filter { it.isNotEmpty() }.distinct()
        return if (clean.isEmpty()) "" else clean.joinToString(separator = " ", prefix = " ", postfix = " ")
    }

    fun decode(stored: String): List<String> = stored.split(' ').filter { it.isNotEmpty() }

    /** The `LIKE` pattern that finds notes with [tag]. */
    fun likePattern(tag: String): String = "% ${tag.trim()} %"
}
