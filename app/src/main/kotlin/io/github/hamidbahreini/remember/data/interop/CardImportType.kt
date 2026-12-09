package io.github.hamidbahreini.remember.data.interop

import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes

/**
 * One column of text to import: the note field it fills, and the other names a header line may give it (compared
 * without case, spaces, "_" or "-").
 */
data class ImportColumn(val field: String, val required: Boolean = false, val aliases: List<String> = emptyList()) {
    /** Every name of the column, as [ImportColumn.key] makes it. */
    val keys: Set<String>
        get() = (aliases + this.field).map { key(it) }.toSet()

    companion object {
        /** A column name the way it is compared: lower case, letters and digits only. */
        fun key(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }
    }
}

private val BasicColumns = listOf(
    ImportColumn("Front", required = true, aliases = listOf("Question")),
    ImportColumn("Back", required = true, aliases = listOf("Answer")),
)

/**
 * The note types cards can be added to from text (SPEC §9.2), with their columns in the order the prompt asks for.
 *
 * @property noteTypeKey the built-in note type the notes get
 * @property template the prompt template for the Gemini app (`assets/prompts/`)
 * @property optionalColumns how many columns at the end a line may leave out when there is no header line (the
 *   Persian meaning, which the prompt asks for only when "Also explain in Persian" is on)
 * @property cardOrder the order a note's new cards are studied in, by card number; numbers not listed come after
 */
enum class CardImportType(
    val noteTypeKey: String,
    val template: String,
    val columns: List<ImportColumn>,
    val optionalColumns: Int = 0,
    val cardOrder: List<Int> = emptyList(),
) {
    FrenchWord(
        noteTypeKey = BuiltInNoteTypes.FrenchWordKey,
        template = "import_french_word",
        columns = listOf(
            ImportColumn("Word", required = true, aliases = listOf("Mot", "French", "Français", "Noun", "Nom")),
            ImportColumn("Gender", aliases = listOf("Genre")),
            ImportColumn("Meaning", aliases = listOf("English", "Translation", "Anglais", "Sens")),
            ImportColumn("IPA", aliases = listOf("Pronunciation", "Phonetics", "API")),
            ImportColumn("Sentence", aliases = listOf("Example", "Example sentence", "Phrase")),
            ImportColumn("SentenceMeaning", aliases = listOf("Sentence translation", "Example translation", "Translation of the sentence")),
            ImportColumn("Notes", aliases = listOf("Note", "Remarks")),
            ImportColumn("MeaningFa", aliases = listOf("Persian", "Farsi", "Persian meaning")),
        ),
        optionalColumns = 1,
        // The listening card first, the say-it card a day later, as in the built-in lessons (SPEC §5.7).
        cardOrder = listOf(1, 0),
    ),
    Cloze(
        noteTypeKey = "cloze",
        template = "import_cloze",
        columns = listOf(
            ImportColumn("Text", required = true, aliases = listOf("Sentence", "Cloze", "Gap sentence")),
            ImportColumn("Meaning", aliases = listOf("Translation", "English", "Definition")),
            ImportColumn("Extra", aliases = listOf("Notes", "Note", "Explanation")),
        ),
    ),
    Phrase(
        noteTypeKey = "phrase",
        template = "import_phrase",
        columns = listOf(
            ImportColumn("Situation", required = true, aliases = listOf("Cue", "Context", "Prompt")),
            ImportColumn("Phrase", required = true, aliases = listOf("Expression", "Answer")),
            ImportColumn("Example", aliases = listOf("Examples", "Variant")),
            ImportColumn("Notes", aliases = listOf("Note", "Remarks")),
        ),
    ),
    Basic(
        noteTypeKey = "basic",
        template = "import_basic",
        columns = BasicColumns,
    ),
    BasicReverse(
        noteTypeKey = "basic-reverse",
        template = "import_basic",
        columns = BasicColumns,
    ),
    ;

    /** The columns a line without a header line must have at least. */
    val minColumns: Int get() = columns.size - optionalColumns

    /**
     * The field that tells whether a note is there already: the word, the gap sentence, the phrase or the front. A
     * phrase's situation is not it: Gemini describes the same situation in other words each time.
     */
    val keyField: String get() = if (this == Phrase) "Phrase" else columns.first().field

    companion object {
        /** The types offered for a deck in [language], the usual one first. */
        fun forLanguage(language: DeckLanguage): List<CardImportType> = when (language) {
            DeckLanguage.French -> listOf(FrenchWord, Cloze, Phrase, Basic)
            DeckLanguage.English -> listOf(Phrase, Cloze, Basic, BasicReverse)
            DeckLanguage.Other -> listOf(Basic, BasicReverse, Cloze, Phrase)
        }
    }
}
