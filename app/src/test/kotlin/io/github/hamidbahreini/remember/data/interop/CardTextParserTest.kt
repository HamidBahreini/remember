package io.github.hamidbahreini.remember.data.interop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading cards from what a chatbot writes, or from a text file (SPEC §9.2). */
class CardTextParserTest {

    private fun parse(text: String, type: CardImportType = CardImportType.FrenchWord) = CardTextParser.parse(text.trimIndent(), type)

    @Test
    fun `Gemini's usual answer, words around a code block with a header line and pipe-separated fields`() {
        val parsed = parse(
            """
            Voici 3 cartes sur la cuisine :

            ```text
            Word | Gender | Meaning | IPA | Sentence | SentenceMeaning | Notes
            la pomme | f | apple | la pɔm | Je mange **une pomme**. | I eat an apple. |
            le pain | m | bread | lə pɛ̃ | Le pain coûte 4,99 ${'$'} ? | Does the bread cost ${'$'}4.99? | *baguette* is one kind.
            l'eau | f | water | lo | | |
            ```

            Bon appétit !
            """,
        )
        assertEquals(emptyList<LineProblem>(), parsed.problems)
        assertEquals(emptyList<ImportWarning>(), parsed.warnings)
        assertEquals(listOf(5, 6, 7), parsed.notes.map { it.line })
        val apple = parsed.notes[0].fields
        assertEquals("la pomme", apple["Word"])
        assertEquals("f", apple["Gender"])
        assertEquals("Je mange <b>une pomme</b>.", apple["Sentence"])
        assertEquals("", apple["Notes"])
        val bread = parsed.notes[1].fields
        assertEquals("Le pain coûte 4,99 ${'$'}\u00A0?", bread["Sentence"])
        assertEquals("<i>baguette</i> is one kind.", bread["Notes"])
        assertEquals(mapOf("Word" to "l'eau", "Gender" to "f", "Meaning" to "water", "IPA" to "lo", "Sentence" to "", "SentenceMeaning" to "", "Notes" to ""), parsed.notes[2].fields)
    }

    @Test
    fun `a Markdown table with outer pipes, the line under the header, its own column order, an escaped pipe, line breaks and a numbering column`() {
        val parsed = parse(
            """
            | # | Meaning | Word | Gender | Notes |
            |---|:---|---|:---:|---|
            | 1 | cat | le chat | m | plural: les chats<br>not: *la chat* |
            | 2 | a or b | **un \| une** | |  |
            """,
        )
        assertEquals(emptyList<ImportWarning>(), parsed.warnings)
        assertEquals(emptyList<LineProblem>(), parsed.problems)
        val cat = parsed.notes[0].fields
        assertEquals(listOf("Meaning", "Word", "Gender", "Notes"), cat.keys.toList())
        assertEquals("le chat", cat["Word"])
        assertEquals("plural: les chats<br>not: <i>la chat</i>", cat["Notes"])
        assertEquals("<b>un | une</b>", parsed.notes[1].fields["Word"])
        assertEquals(4, parsed.notes[1].line)
    }

    @Test
    fun `the header line names columns in other words, with any case and spacing, and a column of its own is named`() {
        val parsed = parse(
            """
            FRENCH | english | sentence meaning | Example sentence | Level
            le chien | dog | The dog sleeps. | Le chien dort. | A1
            """,
        )
        assertEquals(mapOf("Word" to "le chien", "Meaning" to "dog", "SentenceMeaning" to "The dog sleeps.", "Sentence" to "Le chien dort.", "Gender" to "m"), parsed.notes.single().fields)
        assertEquals(listOf(ImportWarning.UnusedColumn("Level")), parsed.warnings)
    }

    @Test
    fun `a header repeated by a second table is skipped`() {
        val parsed = parse(
            """
            | Front | Back |
            |---|---|
            | bonjour | hello |

            | Front | Back |
            |---|---|
            | merci | thank you |
            """,
            CardImportType.Basic,
        )
        assertEquals(listOf("bonjour", "merci"), parsed.notes.map { it.fields["Front"] })
        assertEquals(emptyList<LineProblem>(), parsed.problems)
    }

    @Test
    fun `a header line after other lines with a pipe is found, and a line under it may leave out its last field only`() {
        val parsed = parse(
            """
            Here are the cards, with the fields separated by " | ":
            Word | Gender | Meaning | Notes
            le pain | m | bread
            la gare | f
            - Never use "|" inside a field.
            """,
        )
        assertEquals(listOf(3), parsed.notes.map { it.line })
        assertEquals(mapOf("Word" to "le pain", "Gender" to "m", "Meaning" to "bread", "Notes" to ""), parsed.notes.single().fields)
        assertEquals(
            listOf(LineProblem.ColumnCount(1, 2, 7), LineProblem.ColumnCount(4, 2, 4), LineProblem.ColumnCount(5, 2, 4)),
            parsed.problems,
        )
    }

    @Test
    fun `tab-separated lines, as a spreadsheet copies them`() {
        val parsed = parse("Front\tBack\r\nle livre\tthe book\r\n\r\nla table\tthe table\r\n", CardImportType.Basic)
        assertEquals(listOf(2 to "le livre", 4 to "la table"), parsed.notes.map { it.line to it.fields["Front"] })
        assertEquals("the table", parsed.notes[1].fields["Back"])
    }

    @Test
    fun `CSV with quotes holding commas, quotes and a line break, and a byte order mark`() {
        val parsed = parse(
            "\uFEFFText,Meaning,Extra\n" +
                "\"Je {{c1::suis}}, tu es.\",\"I am, you are.\",\"être, \"\"to be\"\"\"\n" +
                "\"Nous {{c1::avons}} deux enfants.\",We have two children.,\"liaison:\nnous‿avons\"\n" +
                "Elle {{c1::a}} vingt ans.,She is twenty.,\n",
            CardImportType.Cloze,
        )
        assertEquals(emptyList<LineProblem>(), parsed.problems)
        assertEquals(listOf(2, 3, 5), parsed.notes.map { it.line })
        assertEquals(mapOf("Text" to "Je {{c1::suis}}, tu es.", "Meaning" to "I am, you are.", "Extra" to "être, \"to be\""), parsed.notes[0].fields)
        assertEquals("liaison:<br>nous‿avons", parsed.notes[1].fields["Extra"])
    }

    @Test
    fun `CSV from a French spreadsheet, with semicolons`() {
        val parsed = parse("Front;Back\nle prix;the price: 4,99 ${'$'}\n", CardImportType.Basic)
        assertEquals(mapOf("Front" to "le prix", "Back" to "the price: 4,99 ${'$'}"), parsed.notes.single().fields)
    }

    @Test
    fun `without a header line the columns are the prompt's, and their number must fit`() {
        val parsed = parse(
            """
            la pomme | f | apple | la pɔm | Je mange une pomme. | I eat an apple. |
            la pomme | f | apple | la pɔm | Je mange une pomme. | I eat an apple. | | سیب
            le pain | m | bread | lə pɛ̃ | Le pain est bon.
            le lait | m | milk | lə lɛ | Le lait est froid. | The milk is cold. | | | extra
            """,
        )
        assertEquals(listOf(1, 2), parsed.notes.map { it.line })
        assertEquals("سیب", parsed.notes[1].fields["MeaningFa"])
        assertEquals(listOf(LineProblem.ColumnCount(3, 5, 7), LineProblem.ColumnCount(4, 9, 7)), parsed.problems)
    }

    @Test
    fun `list markers in front of lines outside a code block are left out`() {
        val parsed = parse(
            """
            Front | Back
            1. le matin | the morning
            - le soir | the evening
            """,
            CardImportType.Basic,
        )
        assertEquals(listOf("le matin", "le soir"), parsed.notes.map { it.fields["Front"] })
    }

    @Test
    fun `a line without what the cards need is named, and the others are kept`() {
        val cloze = parse(
            """
            Text | Meaning | Extra
            Je suis là. | I am here. |
            Tu {{c1::es}} là. | You are here. |
            """,
            CardImportType.Cloze,
        )
        assertEquals(listOf(LineProblem.NoGap(2)), cloze.problems)
        assertEquals(listOf(3), cloze.notes.map { it.line })

        val phrase = parse("Situation | Phrase\nYou say hello. | \n", CardImportType.Phrase)
        assertEquals(listOf(LineProblem.EmptyField(2, "Phrase")), phrase.problems)
    }

    @Test
    fun `a header line without a column the cards need adds nothing, and says so once`() {
        val parsed = parse(
            """
            Meaning | Gender
            apple | f
            bread | m
            """,
        )
        assertEquals(listOf(LineProblem.MissingColumn(1, "Word")), parsed.problems)
        assertTrue(parsed.notes.isEmpty())
    }

    @Test
    fun `the gender is written m or f, the article tells it where it can, and its absence is named where it can't`() {
        val parsed = parse(
            """
            Word | Gender | Meaning
            le jardin | masculin | garden
            la porte | F. | door
            une chaise | | chair
            l'arbre | | tree
            les ciseaux | — | scissors
            l’heure | f | hour
            manger | | to eat
            """,
        )
        assertEquals(listOf("m", "f", "f", "", "", "f", ""), parsed.notes.map { it.fields["Gender"] })
        assertEquals(listOf(ImportWarning.NoGender(5, "l'arbre"), ImportWarning.NoGender(6, "les ciseaux")), parsed.warnings)
    }

    @Test
    fun `text that holds no cards gives nothing`() {
        val parsed = parse("Sorry, I can't help with that.")
        assertTrue(parsed.notes.isEmpty())
        assertTrue(parsed.warnings.isEmpty())
    }

    @Test
    fun `a first field is compared without markup, case, curly apostrophes or extra spaces`() {
        assertEquals(CardTextParser.sameKey("l'eau"), CardTextParser.sameKey("<b>L’eau</b> "))
        assertEquals("a  b".let(CardTextParser::sameKey), "a b")
    }

    @Test
    fun `text in a field can't become markup of its own`() {
        assertEquals("a &lt;script&gt; &amp; b", CardTextParser.clean("a <script> & b"))
        assertEquals("deux lignes<br>ici", CardTextParser.clean("deux lignes<BR/>ici"))
        assertEquals("la pomme", CardTextParser.clean("`la pomme`"))
    }
}
