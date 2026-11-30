package io.github.hamidbahreini.remember.data.seed

import io.github.hamidbahreini.remember.data.entities.DeckLanguage

/**
 * One note of a built-in lesson. [guid] is fixed, so the note is never added twice.
 *
 * @property cardOrder the template numbers (ords) of the note's cards in the order they are introduced;
 *   cards not listed follow in template order. With "bury siblings" the second card comes a day later.
 * @property since the lesson version that added this note. Updating from an older version adds it;
 *   a missing note from an earlier version was deleted by me and is not brought back.
 */
data class LessonNote(
    val guid: String,
    val noteTypeKey: String,
    val fields: Map<String, String>,
    val cardOrder: List<Int> = emptyList(),
    val since: Int = 1,
)

/**
 * A lesson that comes with the app: a deck with an introduction (see `DeckIntro`) and ready-made notes.
 *
 * @property key identifies the lesson for good; with [version] it is remembered as "installed"
 * @property version raised when the lesson changes. What a new version may change in my decks is
 *   described in `LessonInstaller`: it never deletes anything and never touches what I changed.
 * @property deckName the full deck name; missing parent decks are created
 * @property notes in the order they are introduced (see [LessonNote.cardOrder] for the cards of one note)
 */
data class Lesson(
    val key: String,
    val version: Int,
    val deckName: String,
    val language: DeckLanguage,
    val intro: String,
    val notes: List<LessonNote>,
) {
    /** The tag every note of this lesson gets. */
    val tag: String get() = "lesson-$key"
}

/**
 * The lessons that come with the app. The support language is English (SPEC §2).
 *
 * Everything French here was checked by hand: spelling, accents, IPA and liaison.
 * `BuiltInLessonsTest` guards the mechanical side (every form has its cards, IPA and audio).
 */
object BuiltInLessons {

    // ---------------------------------------------------------------- 01: être and avoir, present tense

    /**
     * One present-tense form: French, IPA, English meaning (the cue of the production card, with enough
     * detail to point to exactly one form) and a pronunciation note. [gloss] is the short meaning for the table.
     */
    private class Form(val id: String, val french: String, val ipa: String, val meaning: String, val note: String = "", val gloss: String = meaning)

    private val Etre = listOf(
        Form("etre-je", "je suis", "ʒə sɥi", "I am"),
        Form("etre-tu", "tu es", "ty ɛ", "you are (to one person you know well)", "The <b>u</b> of <i>tu</i> is /y/: say “ee” and round your lips. It is not the “oo” of <i>tout</i>.", gloss = "you are (informal)"),
        Form("etre-il", "il est", "il ɛ", "he is"),
        Form("etre-elle", "elle est", "ɛl ɛ", "she is"),
        Form("etre-on", "on est", "ɔ̃.n‿ɛ", "we are (everyday speech, with <i>on</i>)", "Liaison: on‿est, the <b>n</b> is pronounced. In everyday French <i>on</i> usually means “we”.", gloss = "we are (everyday)"),
        Form("etre-nous", "nous sommes", "nu sɔm", "we are (with <i>nous</i>)", note = "", gloss = "we are"),
        Form("etre-vous", "vous êtes", "vu.z‿ɛt", "you are (polite, or to several people)", "Liaison: vous‿êtes, the <b>s</b> of <i>vous</i> sounds /z/.", gloss = "you are (polite or plural)"),
        Form("etre-ils", "ils sont", "il sɔ̃", "they are (men, or a mixed group)", "/s/, no liaison. Compare: ils‿ont /il.z‿ɔ̃/ = they have.", gloss = "they are (masculine)"),
        Form("etre-elles", "elles sont", "ɛl sɔ̃", "they are (women)", "/s/, no liaison. Compare: elles‿ont /ɛl.z‿ɔ̃/ = they have.", gloss = "they are (feminine)"),
    )

    private val Avoir = listOf(
        Form("avoir-je", "j'ai", "ʒe", "I have", "Elision: <i>je</i> + <i>ai</i> → <b>j'ai</b>."),
        Form("avoir-tu", "tu as", "ty a", "you have (to one person you know well)", note = "", gloss = "you have (informal)"),
        Form("avoir-il", "il a", "il a", "he has"),
        Form("avoir-elle", "elle a", "ɛl a", "she has"),
        Form("avoir-on", "on a", "ɔ̃.n‿a", "we have (everyday speech, with <i>on</i>)", "Liaison: on‿a, the <b>n</b> is pronounced.", gloss = "we have (everyday)"),
        Form("avoir-nous", "nous avons", "nu.z‿a.vɔ̃", "we have (with <i>nous</i>)", "Liaison: nous‿avons, the <b>s</b> of <i>nous</i> sounds /z/.", gloss = "we have"),
        Form("avoir-vous", "vous avez", "vu.z‿a.ve", "you have (polite, or to several people)", "Liaison: vous‿avez, the <b>s</b> of <i>vous</i> sounds /z/.", gloss = "you have (polite or plural)"),
        Form("avoir-ils", "ils ont", "il.z‿ɔ̃", "they have (men, or a mixed group)", "Liaison: ils‿ont, with /z/. Compare: ils sont /il sɔ̃/ = they are.", gloss = "they have (masculine)"),
        Form("avoir-elles", "elles ont", "ɛl.z‿ɔ̃", "they have (women)", "Liaison: elles‿ont, with /z/. Compare: elles sont /ɛl sɔ̃/ = they are.", gloss = "they have (feminine)"),
    )

    /** A sentence with one gap: French with the answer marked as cloze, and its English meaning. */
    private class Sentence(val id: String, val french: String, val meaning: String, val extra: String = "", val since: Int = 1)

    // \u00A0 is the non-breaking space French puts before ? and !, so they never wrap onto a new line.
    private const val NoArticle = "After <i>être</i>, no article before a job (or “student”): <i>je suis étudiant</i>, " +
        "<i>il est médecin</i>, not <i>il est un médecin</i>."
    private val EtreSentences = listOf(
        Sentence("etre-1", "Je {{c1::suis}} étudiant.", "I am a student.", NoArticle),
        Sentence("etre-2", "Tu {{c1::es}} fatigué\u00A0?", "Are you tired?"),
        Sentence("etre-3", "Il {{c1::est}} médecin.", "He is a doctor.", NoArticle),
        Sentence("etre-4", "Elle {{c1::est}} française.", "She is French."),
        Sentence("etre-5", "On {{c1::est}} en retard.", "We're late."),
        Sentence("etre-6", "Nous {{c1::sommes}} à Paris.", "We are in Paris."),
        Sentence("etre-7", "Vous {{c1::êtes}} prêts\u00A0?", "Are you ready? (to several people)"),
        Sentence("etre-8", "Ils {{c1::sont}} à la maison.", "They are at home."),
        Sentence("etre-9", "Elles {{c1::sont}} contentes.", "They are happy.", since = 3),
    )

    private const val AvoirNotBe = "French uses <i>avoir</i> here, where English uses “to be”."
    private val AvoirSentences = listOf(
        Sentence("avoir-1", "J'{{c1::ai}} trente ans.", "I am thirty years old.", AvoirNotBe),
        Sentence("avoir-2", "Tu {{c1::as}} faim\u00A0?", "Are you hungry?", AvoirNotBe),
        Sentence("avoir-8", "Il {{c1::a}} un frère.", "He has a brother.", since = 3),
        Sentence("avoir-3", "Elle {{c1::a}} un chat.", "She has a cat."),
        Sentence("avoir-4", "On {{c1::a}} soif.", "We're thirsty.", AvoirNotBe),
        Sentence(
            "avoir-5", "Nous {{c1::avons}} deux enfants.", "We have two children.",
            "Two liaisons, both with /z/: nous‿avons and deux‿enfants /dø.z‿ɑ̃.fɑ̃/.",
        ),
        Sentence("avoir-6", "Vous {{c1::avez}} une voiture\u00A0?", "Do you have a car?"),
        Sentence("avoir-7", "Ils {{c1::ont}} froid.", "They are cold.", AvoirNotBe),
        Sentence(
            "avoir-9", "Elles {{c1::ont}} vingt ans.", "They are twenty years old.",
            "$AvoirNotBe Two liaisons: elles‿ont with /z/, vingt‿ans with /t/.", since = 3,
        ),
    )

    private const val LessonKey = "fr-g01"
    private fun guid(part: String) = "remember:$LessonKey:$part"

    // French Word cards: 0 = say it (English cue → French), 1 = listen (audio → meaning).
    private const val SayIt = 0
    private const val Listen = 1

    // I hear a form before I have to produce it: the listening card first, the say-it card a day later.
    private fun formNote(form: Form) = LessonNote(
        guid("form-${form.id}"), "french-word",
        mapOf("Word" to form.french, "Meaning" to form.meaning, "IPA" to form.ipa, "Notes" to form.note),
        cardOrder = listOf(Listen, SayIt),
    )

    private fun sentenceNote(sentence: Sentence) = LessonNote(
        guid("cloze-${sentence.id}"), "cloze",
        mapOf("Text" to sentence.french, "Meaning" to sentence.meaning, "Extra" to sentence.extra),
        since = sentence.since,
    )

    private fun pairNote(id: String, be: String, have: String) = LessonNote(
        guid("pair-$id"), "minimal-pair",
        mapOf(
            "WordA" to be, "MeaningA" to "they are", "WordB" to have, "MeaningB" to "they have",
            "Note" to "<i>sont</i> starts with /s/. In <i>${have.replace(" ", "‿")}</i> the liaison gives /z/.",
        ),
    )

    private fun row(form: Form): String {
        // The tie ‿ marks a liaison in the table; it is not part of the spelling.
        val shown = if ("‿" in form.ipa) form.french.replaceFirst(" ", "<span class=\"tie\">‿</span>") else form.french
        return "<tr><td class=\"fr\">$shown</td><td class=\"ipa\">/${form.ipa}/</td><td>${form.gloss}</td>" +
            "<td>[tts fr_FR:${form.french}]</td></tr>"
    }

    // The phrase and its play button stay on one line together.
    private fun say(french: String) = "<span class=\"say\"><span class=\"fr\">$french</span> [tts fr_FR:${french.replace("‿", " ")}]</span>"

    private val EtreAvoirIntro = """
        <h2>être and avoir in the present tense</h2>
        <p><b>être</b> means “to be” and <b>avoir</b> means “to have”. They are the two most used verbs in French.
        Both are irregular, so each form is learned by heart.</p>
        <p>Tap ▶ to hear a form (🐢 plays it slowly), then say it aloud yourself.</p>

        <h3>être: to be</h3>
        <table class="forms">${Etre.joinToString("") { row(it) }}</table>

        <h3>avoir: to have</h3>
        <table class="forms">${Avoir.joinToString("") { row(it) }}</table>

        <h3>Seven things to notice</h3>
        <ol>
        <li><b>Elision.</b> Before a vowel sound, <i>je</i> loses its e: <i>je</i> + <i>ai</i> → ${say("j'ai")}</li>
        <li><b>Liaison.</b> A final consonant that is normally silent is pronounced when the next word starts with a vowel sound.
            The <b>s</b> then sounds /z/: ${say("nous‿avons")} ${say("vous‿avez")} ${say("vous‿êtes")} ${say("ils‿ont")} ${say("elles‿ont")}
            And the <b>n</b> of <i>on</i> is heard: ${say("on‿a")} ${say("on‿est")}
            <br>The ‿ is only a pronunciation mark in this lesson; it is never written.
            Between a pronoun and its verb (nous‿avons, ils‿ont, on‿a) the liaison is always made.</li>
        <li><b>Enchaînement</b> is not the same as liaison. A consonant that is always pronounced, like the
            <b>l</b> of <i>il</i> and <i>elle</i>, joins the vowel that follows, so the two words sound like one:
            ${say("il est")} [i.lɛ], ${say("elle a")} [ɛ.la]. Listen for [i.lɛ], not “il” and then “est”.</li>
        <li><b>One sound changes the meaning.</b> ${say("ils sont")} has /s/ and means “they are”.
            ${say("ils‿ont")} has /z/ and means “they have”.</li>
        <li><b>The u of <i>tu</i> is /y/.</b> Say “ee” and round your lips, without moving your tongue.
            Compare ${say("tu")} (you) with ${say("tout")} (everything), which has the “oo” sound /u/.</li>
        <li><b><i>on</i> often means “we”.</b> In everyday speech people say ${say("On a faim.")}
            rather than ${say("Nous avons faim.")} Both mean “We are hungry.”</li>
        <li><b>avoir where English says “to be”.</b> Age: ${say("J'ai trente ans.")} (I am thirty.)
            And physical states and some feelings: ${say("J'ai faim.")} (I am hungry.) ${say("J'ai soif.")} (I am thirsty.)
            ${say("J'ai froid.")} (I am cold.) ${say("J'ai chaud.")} (I am hot.) ${say("J'ai peur.")} (I am afraid.)
            <b>Careful:</b> for “I'm hot” and “I'm cold” never say <i>je suis chaud</i> or <i>je suis froid</i>.
            Those mean something else: <i>je suis froid</i> describes a cold personality, and <i>je suis chaud</i>
            is slang (“I'm up for it”, or worse).</li>
        </ol>

        <h3>The cards</h3>
        <ul>
        <li><b>Say it:</b> you see the English and say the French aloud before you look.</li>
        <li><b>Listen:</b> you hear a form and say what it means.</li>
        <li><b>Fill the gap:</b> a short sentence with the verb missing.</li>
        <li><b>sont or ont?</b> you hear one of the two and pick it.</li>
        </ul>
    """.trimIndent()

    /** The avoir forms, each sont/ont pair right after the form that completes it ("ils ont", "elles ont"). */
    private val AvoirWithPairs = Avoir.flatMap { form ->
        listOf(formNote(form)) + when (form.id) {
            "avoir-ils" -> listOf(pairNote("ils", "ils sont", "ils ont"))
            "avoir-elles" -> listOf(pairNote("elles", "elles sont", "elles ont"))
            else -> emptyList()
        }
    }

    val EtreAvoirPresent = Lesson(
        key = LessonKey,
        // 1: say-it cards first, pairs last. 2 (2026-11-29): listening first, pairs once both forms were heard.
        // 3 (2026-11-29, after a second reviewer): liaison and enchaînement notes, the hot/cold warning,
        // notes on three sentences, and three new sentences so that every form appears in one.
        version = 3,
        deckName = "Français::Grammaire::01 être & avoir (présent)",
        language = DeckLanguage.French,
        intro = EtreAvoirIntro,
        // être first, then avoir, each with its sentences.
        notes = Etre.map(::formNote) + EtreSentences.map(::sentenceNote) + AvoirWithPairs + AvoirSentences.map(::sentenceNote),
    )

    val All: List<Lesson> = listOf(EtreAvoirPresent)
}
