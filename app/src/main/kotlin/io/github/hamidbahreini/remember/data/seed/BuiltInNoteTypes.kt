package io.github.hamidbahreini.remember.data.seed

import io.github.hamidbahreini.remember.data.entities.CardTemplate
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.FieldDirection.Auto
import io.github.hamidbahreini.remember.data.entities.FieldDirection.Rtl
import io.github.hamidbahreini.remember.data.entities.FieldKind.Audio
import io.github.hamidbahreini.remember.data.entities.FieldKind.Image
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeKind

/**
 * The note types that come with the app (SPEC §5.1).
 *
 * They are stored in the database like my own types, marked with a [NoteTypeEntity.builtInKey].
 * To change one in a later app version, change it here and raise its `builtInVersion`;
 * the app then updates the stored copy at the next start. Never remove or rename a field:
 * notes keep their content by field name.
 */
object BuiltInNoteTypes {
    /** The field that only I fill; AI may never change it (CLAUDE.md rule 3). */
    const val MyPhotoField = "MyPhoto"

    private const val Answer = "<hr class=\"answer\">"

    // Colours come from CSS variables that the card view sets from the app theme and my settings.
    private val Css = """
        .card { font-family: sans-serif; font-size: 22px; line-height: 1.5; text-align: center; color: var(--text, #161D1C); }
        .field { display: inline-block; max-width: 100%; }
        img.field { display: block; margin: 0 auto 12px; max-width: 100%; max-height: 45vh; border-radius: 12px; }
        hr.answer { border: 0; border-top: 1px solid var(--line, #BEC9C6); margin: 16px 0; }
        .word { font-size: 1.6em; font-weight: 600; }
        .gender-m { color: var(--gender-m, #1565C0); }
        .gender-f { color: var(--gender-f, #C62828); }
        .ipa, .muted, .notes { font-size: 0.8em; opacity: 0.75; }
        .meaning { font-size: 1.2em; margin-top: 8px; }
        .sentence, .example, .explanation, .extra { margin-top: 16px; }
        .card > .sentence:first-child { margin-top: 0; font-size: 1.2em; }
        .attempt, .attempt .field { text-decoration: line-through; }
        .attempt { font-size: 0.85em; opacity: 0.75; }
        .cloze { font-weight: 700; color: var(--accent, #006A63); }
        .pair { display: flex; gap: 12px; justify-content: center; }
        .pair > div { flex: 1; }
        .pair img.field { max-height: 30vh; }
        a.play { display: inline-block; margin: 8px; padding: 6px 18px; border-radius: 999px; text-decoration: none;
            background: var(--button, #CCE8E4); color: var(--on-button, #051F1D); }
        .template-error { color: #BA1A1A; font-size: 0.8em; }
    """.trimIndent()

    private val Basic = NoteTypeEntity(
        name = "Basic", builtInKey = "basic", builtInVersion = 1, css = Css,
        fields = listOf(FieldDef("Front", Auto), FieldDef("Back", Auto)),
        templates = listOf(CardTemplate(0, "Front → Back", "{{Front}}", "{{FrontSide}}$Answer{{Back}}")),
    )

    private val BasicReversed = Basic.copy(
        name = "Basic + reverse", builtInKey = "basic-reverse",
        templates = Basic.templates + CardTemplate(1, "Back → Front", "{{Back}}", "{{FrontSide}}$Answer{{Front}}"),
    )

    private const val WordWithGender = "<div class=\"word gender-{{Gender}}\">{{Word}}</div>"
    private const val WordAudio = "{{Audio}}{{^Audio}}{{tts fr_FR:Word}}{{/Audio}}"

    // English is the support language; a Persian meaning is optional and shown small when it is filled (SPEC §2).
    // As a prompt, the English meaning comes first; the Persian one is used only when there is no English one.
    private const val MeaningAsPrompt = "<div class=\"meaning\">{{Meaning}}{{^Meaning}}{{MeaningFa}}{{/Meaning}}</div>"

    // My own photo wins over the stock picture. Without any picture, the meaning is the prompt.
    private const val PictureOrMeaning =
        "{{#MyPhoto}}{{MyPhoto}}{{/MyPhoto}}" +
            "{{^MyPhoto}}{{Picture}}{{^Picture}}$MeaningAsPrompt{{/Picture}}{{/MyPhoto}}"
    private const val Picture = "{{#MyPhoto}}{{MyPhoto}}{{/MyPhoto}}{{^MyPhoto}}{{Picture}}{{/MyPhoto}}"
    private const val WordDetails =
        "{{#IPA}}<div class=\"ipa\">/{{IPA}}/</div>{{/IPA}}" +
            "{{#Sentence}}<div class=\"sentence\">{{Sentence}} {{tts fr_FR:Sentence}}</div>{{/Sentence}}" +
            "{{#SentenceMeaning}}<div class=\"muted\">{{SentenceMeaning}}</div>{{/SentenceMeaning}}" +
            "{{#Notes}}<div class=\"notes\">{{Notes}}</div>{{/Notes}}"
    private const val Meanings =
        "{{#Meaning}}<div class=\"meaning\">{{Meaning}}</div>{{/Meaning}}{{#MeaningFa}}<div class=\"muted\">{{MeaningFa}}</div>{{/MeaningFa}}"

    // On the back of "Picture → Word": after a picture, both meanings. After the English meaning as the prompt,
    // only the Persian one is new; the English one is not repeated.
    private const val MeaningsAfterPrompt =
        "{{#MyPhoto}}$Meanings{{/MyPhoto}}" +
            "{{^MyPhoto}}{{#Picture}}$Meanings{{/Picture}}" +
            "{{^Picture}}{{#Meaning}}{{#MeaningFa}}<div class=\"muted\">{{MeaningFa}}</div>{{/MeaningFa}}{{/Meaning}}{{/Picture}}{{/MyPhoto}}"

    private val FrenchWord = NoteTypeEntity(
        name = "French Word (picture)", builtInKey = "french-word", builtInVersion = 1, css = Css,
        fields = listOf(
            FieldDef("Word"), FieldDef("Gender"), FieldDef("Meaning"), FieldDef("MeaningFa", Rtl),
            FieldDef("Picture", kind = Image), FieldDef(MyPhotoField, kind = Image), FieldDef("Audio", kind = Audio),
            FieldDef("Sentence"), FieldDef("SentenceMeaning"), FieldDef("IPA"), FieldDef("Notes", Auto),
        ),
        templates = listOf(
            // I say the word with its article aloud.
            CardTemplate(0, "Picture → Word", PictureOrMeaning, "{{FrontSide}}$Answer$WordWithGender$WordAudio$MeaningsAfterPrompt$WordDetails"),
            // Listening: the audio plays, there is no text on the front.
            CardTemplate(1, "Audio → Meaning", "{{#Word}}$WordAudio{{/Word}}", "{{FrontSide}}$Answer$WordWithGender$Meanings$Picture$WordDetails"),
            CardTemplate(2, "Word → Meaning", "{{#Word}}$WordWithGender{{/Word}}", "{{FrontSide}}$Answer$WordAudio$Meanings$Picture$WordDetails", enabled = false),
        ),
    )

    // "{{tts:Field}}" reads in the language of the deck, so these types work for French and for English decks.
    private fun heard(letter: String) = "{{#Word$letter}}{{Audio$letter}}{{^Audio$letter}}{{tts:Word$letter}}{{/Audio$letter}}{{/Word$letter}}"
    private fun option(letter: String) = "<div>{{Picture$letter}}<div class=\"word\">{{Word$letter}}</div></div>"
    private fun answer(letter: String) =
        "<div>{{Picture$letter}}<div class=\"word\">{{Word$letter}}</div>{{#Meaning$letter}}<div class=\"meaning\">{{Meaning$letter}}</div>{{/Meaning$letter}}</div>"

    private val MinimalPair = NoteTypeEntity(
        name = "Minimal Pair", builtInKey = "minimal-pair", builtInVersion = 1, css = Css,
        fields = listOf(
            FieldDef("WordA"), FieldDef("MeaningA"), FieldDef("PictureA", kind = Image), FieldDef("AudioA", kind = Audio),
            FieldDef("WordB"), FieldDef("MeaningB"), FieldDef("PictureB", kind = Image), FieldDef("AudioB", kind = Audio), FieldDef("Note", Auto),
        ),
        templates = listOf("A", "B").mapIndexed { index, letter ->
            // The front plays one word and shows both options (pictures if there are any, and the written words);
            // I pick the one I heard. The back shows which one it was.
            CardTemplate(
                index, "Hear $letter",
                heard(letter) + "{{#Word$letter}}<div class=\"pair\">${option("A")}${option("B")}</div>{{/Word$letter}}",
                heard(letter) + "<div class=\"pair\">${answer(letter)}</div>{{#Note}}<div class=\"notes\">{{Note}}</div>{{/Note}}",
            )
        },
    )

    private val Phrase = NoteTypeEntity(
        name = "Phrase (production)", builtInKey = "phrase", builtInVersion = 1, css = Css,
        fields = listOf(FieldDef("Situation", Auto), FieldDef("Phrase"), FieldDef("Example"), FieldDef("Audio", kind = Audio), FieldDef("Notes", Auto)),
        templates = listOf(
            // I say the phrase aloud.
            CardTemplate(
                0, "Situation → Phrase", "{{Situation}}",
                "{{FrontSide}}$Answer<div class=\"word\">{{Phrase}}</div>{{Audio}}{{^Audio}}{{tts:Phrase}}{{/Audio}}" +
                    "{{#Example}}<div class=\"example\">{{Example}}</div>{{/Example}}{{#Notes}}<div class=\"notes\">{{Notes}}</div>{{/Notes}}",
            ),
        ),
    )

    private val Cloze = NoteTypeEntity(
        name = "Cloze", kind = NoteTypeKind.Cloze, builtInKey = "cloze", builtInVersion = 1, css = Css,
        fields = listOf(FieldDef("Text", Auto), FieldDef("Meaning", Auto), FieldDef("Extra", Auto), FieldDef("Audio", kind = Audio)),
        templates = listOf(
            // The meaning is shown with the question: it says which word is wanted ("We are cold." → "Nous avons froid.").
            CardTemplate(
                0, "Cloze",
                "<div class=\"sentence\">{{cloze:Text}}</div>{{#Meaning}}<div class=\"muted\">{{Meaning}}</div>{{/Meaning}}",
                "<div class=\"sentence\">{{cloze:Text}}</div>{{Audio}}{{^Audio}}{{tts:Text}}{{/Audio}}" +
                    "{{#Meaning}}<div class=\"muted\">{{Meaning}}</div>{{/Meaning}}{{#Extra}}<div class=\"extra\">{{Extra}}</div>{{/Extra}}",
            ),
        ),
    )

    private val ErrorFix = NoteTypeEntity(
        name = "Error Fix", builtInKey = "error-fix", builtInVersion = 1, css = Css,
        fields = listOf(FieldDef("Intended", Auto), FieldDef("Correct"), FieldDef("MyAttempt"), FieldDef("Explanation", Auto), FieldDef("Category")),
        templates = listOf(
            // I produce the correct sentence.
            CardTemplate(
                0, "Intended → Correct", "{{Intended}}",
                "{{FrontSide}}$Answer<div class=\"word\">{{Correct}}</div>{{tts:Correct}}{{#MyAttempt}}<div class=\"attempt\">{{MyAttempt}}</div>{{/MyAttempt}}" +
                    "{{#Explanation}}<div class=\"explanation\">{{Explanation}}</div>{{/Explanation}}{{#Category}}<div class=\"muted\">{{Category}}</div>{{/Category}}",
            ),
        ),
    )

    val All: List<NoteTypeEntity> = listOf(Basic, BasicReversed, FrenchWord, MinimalPair, Phrase, Cloze, ErrorFix)
}
