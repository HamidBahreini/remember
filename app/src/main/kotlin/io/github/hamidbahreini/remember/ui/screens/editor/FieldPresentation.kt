package io.github.hamidbahreini.remember.ui.screens.editor

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes
import java.util.Locale

/** How the editor asks for a field's content. */
enum class FieldInput {
    Text,

    /** A choice of masculine, feminine or none, stored as "m", "f" or "". */
    Gender,
}

/**
 * How the fields of the built-in note types are shown in the editor: a friendly label in the app's language
 * instead of the field's name in the data ("Meaning (Persian, optional)" for "MeaningFa"), and the kind of input.
 * The names in the data stay as they are: templates and stored notes use them. My own note types show
 * their field names.
 */
object FieldPresentation {
    const val WordField = "Word"
    const val GenderField = "Gender"

    /**
     * True for the French Word type and for my copies of it: a type with the text fields "Word" and "Gender".
     * Its gender is a choice, filled in from the article of the word.
     */
    fun hasFrenchGender(type: NoteTypeEntity): Boolean =
        (type.builtInKey == BuiltInNoteTypes.FrenchWordKey || type.builtInKey == null) &&
            type.fields.any { it.name == WordField && it.kind == FieldKind.Text } &&
            type.fields.any { it.name == GenderField && it.kind == FieldKind.Text }

    fun input(type: NoteTypeEntity, def: FieldDef): FieldInput =
        if (def.name == GenderField && hasFrenchGender(type)) FieldInput.Gender else FieldInput.Text

    /** The label of a built-in type's field, or null for any other field (its own name is shown then). */
    @StringRes
    fun labelRes(type: NoteTypeEntity, field: String): Int? = when (type.builtInKey) {
        "basic", "basic-reverse" -> when (field) {
            "Front" -> R.string.field_front
            "Back" -> R.string.field_back
            else -> null
        }
        BuiltInNoteTypes.FrenchWordKey -> when (field) {
            "Word" -> R.string.field_word_with_article
            "Gender" -> R.string.field_gender
            "Meaning" -> R.string.field_meaning
            "MeaningFa" -> R.string.field_meaning_persian
            "Picture" -> R.string.field_picture
            "Audio" -> R.string.field_recording
            "Sentence" -> R.string.field_sentence
            "SentenceMeaning" -> R.string.field_sentence_meaning
            "IPA" -> R.string.field_ipa
            "Notes" -> R.string.field_notes
            else -> null
        }
        "minimal-pair" -> when (field) {
            "WordA" -> R.string.field_word_a
            "MeaningA" -> R.string.field_meaning_a
            "PictureA" -> R.string.field_picture_a
            "AudioA" -> R.string.field_recording_a
            "WordB" -> R.string.field_word_b
            "MeaningB" -> R.string.field_meaning_b
            "PictureB" -> R.string.field_picture_b
            "AudioB" -> R.string.field_recording_b
            "Note" -> R.string.field_notes
            else -> null
        }
        "phrase" -> when (field) {
            "Situation" -> R.string.field_situation
            "Phrase" -> R.string.field_phrase
            "Example" -> R.string.field_example
            "Audio" -> R.string.field_recording
            "Notes" -> R.string.field_notes
            else -> null
        }
        "cloze" -> when (field) {
            "Text" -> R.string.field_cloze_text
            "Meaning" -> R.string.field_meaning
            "Extra" -> R.string.field_extra
            "Audio" -> R.string.field_recording
            else -> null
        }
        "error-fix" -> when (field) {
            "Intended" -> R.string.field_intended
            "Correct" -> R.string.field_correct
            "MyAttempt" -> R.string.field_my_attempt
            "Explanation" -> R.string.field_explanation
            "Category" -> R.string.field_category
            else -> null
        }
        else -> null
    }
}

/** The label the editor shows for [field] of [type]. */
@Composable
fun fieldLabel(type: NoteTypeEntity, field: String): String =
    FieldPresentation.labelRes(type, field)?.let { stringResource(it) } ?: field

/** The gender a French article gives away. */
object FrenchGender {
    const val Masculine = "m"
    const val Feminine = "f"
    const val None = ""

    /**
     * "m" after le or un, "f" after la or une, as soon as a noun follows. Null when the article doesn't say
     * (l', les, des) or there is none: then I choose.
     */
    fun fromArticle(word: String): String? =
        when (word.trim().lowercase(Locale.FRENCH).substringBefore(' ', missingDelimiterValue = "")) {
            "le", "un" -> Masculine
            "la", "une" -> Feminine
            else -> null
        }

    /** What is stored, read leniently: "M" or " f " count too; anything else is "none". */
    fun of(stored: String): String = when (stored.trim().lowercase(Locale.ROOT)) {
        Masculine -> Masculine
        Feminine -> Feminine
        else -> None
    }
}
