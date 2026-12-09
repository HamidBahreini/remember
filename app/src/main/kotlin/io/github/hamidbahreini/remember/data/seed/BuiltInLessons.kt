package io.github.hamidbahreini.remember.data.seed

import io.github.hamidbahreini.remember.data.entities.DeckLanguage

/**
 * One note of a built-in lesson. [guid] is fixed, so the note is never added twice.
 *
 * @property cardOrder the template numbers (ords) of the note's cards in the order they are introduced;
 *   cards not listed follow in template order. With "bury siblings" the second card comes a day later.
 * @property since the lesson version that added this note. Updating from an older version adds it;
 *   a missing note from an earlier version was deleted by me and is not brought back.
 * @property media pictures that come with the app: field name → path in the app's assets
 *   ("lessons/fr-v01/maison.png"). When the lesson is added, the file is copied into my media folder and
 *   the field gets its file name (see `LessonMedia`). A picture never changes under the same path.
 */
data class LessonNote(
    val guid: String,
    val noteTypeKey: String,
    val fields: Map<String, String>,
    val cardOrder: List<Int> = emptyList(),
    val since: Int = 1,
    val media: Map<String, String> = emptyMap(),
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

    // ---------------------------------------------------------------- Vocabulaire 01: home and everyday life

    /**
     * One noun: with its article, gender ("m" or "f"), IPA of article and noun together, English meaning,
     * a short sentence (the noun in bold) with its meaning, and a note. [id] is also the name of its picture.
     */
    private class Noun(
        val id: String, val word: String, val gender: String, val ipa: String, val meaning: String,
        val sentence: String, val sentenceMeaning: String, val note: String = "",
    )

    private const val M = "m"
    private const val F = "f"

    /** For the sentences that use the partitive before a lesson teaches it (two cards and the introduction). */
    private const val Partitive = "<i>du</i> / <i>de la</i> / <i>de l'</i> mean “some” with things you don't count; a later lesson covers this."

    // The sentences use être and avoir from lesson 01 wherever that is natural.
    private val HomeNouns = listOf(
        // At home
        Noun("maison", "la maison", F, "la mɛ.zɔ̃", "house, home", "<b>La maison</b> est grande.", "The house is big.", "<i>à la maison</i> = at home."),
        Noun("porte", "la porte", F, "la pɔʁt", "door", "<b>La porte</b> est ouverte.", "The door is open."),
        Noun(
            "fenetre", "la fenêtre", F, "la fə.nɛtʁ", "window", "<b>La fenêtre</b> est fermée.", "The window is closed.",
            "In everyday speech the first <b>e</b> is often dropped: /la fnɛtʁ/.",
        ),
        Noun("lit", "le lit", M, "lə li", "bed", "Je suis dans <b>mon lit</b>.", "I am in my bed.", "The final <b>t</b> is silent. <i>au lit</i> = in bed."),
        Noun("chaise", "la chaise", F, "la ʃɛz", "chair", "Nous avons quatre <b>chaises</b>.", "We have four chairs."),
        Noun("cle", "la clé", F, "la kle", "key", "J'ai <b>la clé</b> de la maison.", "I have the key to the house.", "Also spelled <i>la clef</i>, with the same pronunciation."),
        Noun("douche", "la douche", F, "la duʃ", "shower", "Il est sous <b>la douche</b>.", "He is in the shower.", "French says <i>sous la douche</i>, “under the shower”."),
        // Food and drink
        Noun("pain", "le pain", M, "lə pɛ̃", "bread", "<b>Le pain</b> est chaud.", "The bread is warm.", "<b>ain</b> is the nasal vowel /ɛ̃/; the n itself is not pronounced."),
        Noun(
            "fromage", "le fromage", M, "lə fʁɔ.maʒ", "cheese", "J'aime <b>le fromage</b>.", "I like cheese.",
            "Nouns in <b>-age</b> are almost always masculine. After <i>aimer</i>, French keeps the article: <i>j'aime le fromage</i>.",
        ),
        Noun("pomme", "la pomme", F, "la pɔm", "apple", "Elle a <b>une pomme</b>.", "She has an apple."),
        Noun(
            "eau", "l'eau", F, "lo", "water", "Tu as <b>de l'eau</b> ?", "Do you have any water?",
            "Feminine: <i>de l'eau froide</i>, cold water. Three letters, one sound: /o/. $Partitive",
        ),
        Noun("lait", "le lait", M, "lə lɛ", "milk", "<b>Le lait</b> est froid.", "The milk is cold.", "The final <b>t</b> is silent."),
        Noun("cafe", "le café", M, "lə ka.fe", "coffee", "<b>Le café</b> est prêt.", "The coffee is ready.", "Also the place: <i>un café</i>."),
        Noun(
            "oeuf", "l'œuf", M, "lœf", "egg", "J'ai <b>un œuf</b> et du pain.", "I have an egg and some bread.",
            "Masculine: <i>un‿œuf</i> /œ̃.n‿œf/. In the plural the f and the s are silent and the vowel changes: <i>des‿œufs</i> /de.z‿ø/. " +
                Partitive,
        ),
        Noun(
            "poisson", "le poisson", M, "lə pwa.sɔ̃", "fish", "<b>Le poisson</b> est frais.", "The fish is fresh.",
            "<b>ss</b> is /s/. With one s, <i>le poison</i> /pwa.zɔ̃/ is “poison”.",
        ),
        Noun(
            "gateau", "le gâteau", M, "lə ɡɑ.to", "cake", "<b>Le gâteau</b> est pour toi.", "The cake is for you.",
            "Nouns in <b>-eau</b> are masculine, except <i>l'eau</i> and <i>la peau</i>. Plural with x: <i>des gâteaux</i>. " +
                "Today most speakers say /ɡa.to/, with the vowel of <i>la</i>.",
        ),
        // The family
        Noun(
            "grandmere", "la grand-mère", F, "la ɡʁɑ̃.mɛʁ", "grandmother", "<b>Ma grand-mère</b> est très gentille.", "My grandmother is very kind.",
            "<i>grand</i> takes no -e here, although the word is feminine.",
        ),
        Noun("grandpere", "le grand-père", M, "lə ɡʁɑ̃.pɛʁ", "grandfather", "<b>Mon grand-père</b> est à la maison.", "My grandfather is at home."),
        Noun("bebe", "le bébé", M, "lə be.be", "baby", "<b>Le bébé</b> a faim.", "The baby is hungry.", "Masculine for a boy or a girl. <i>avoir faim</i> = to be hungry (lesson 01)."),
        Noun(
            "homme", "l'homme", M, "lɔm", "man", "<b>L'homme</b> est grand.", "The man is tall.",
            "Masculine: <i>un‿homme</i> /œ̃.n‿ɔm/. The h is not pronounced, and <i>le</i> becomes <i>l'</i> before this word.",
        ),
        Noun(
            "femme", "la femme", F, "la fam", "woman; wife", "<b>La femme</b> est médecin.", "The woman is a doctor.",
            "Pronounced /fam/, with the vowel of <i>la</i>. <i>ma femme</i> = my wife. After <i>être</i>, no article before a job (lesson 01).",
        ),
        Noun(
            "fille", "la fille", F, "la fij", "girl; daughter", "Ils ont <b>une fille</b>.", "They have a daughter.",
            "<b>-ille</b> is /ij/ here, but <i>ville</i> /vil/ and <i>mille</i> /mil/ keep the /l/.",
        ),
        // Everyday objects
        Noun("livre", "le livre", M, "lə livʁ", "book", "J'ai <b>un nouveau livre</b>.", "I have a new book."),
        Noun("telephone", "le téléphone", M, "lə te.le.fɔn", "phone", "Tu as <b>mon téléphone</b> ?", "Do you have my phone?"),
        Noun(
            "ordinateur", "l'ordinateur", M, "lɔʁ.di.na.tœʁ", "computer", "<b>L'ordinateur</b> est sur la table.", "The computer is on the table.",
            "Masculine: <i>un‿ordinateur</i> /œ̃.n‿ɔʁ.di.na.tœʁ/.",
        ),
        Noun("voiture", "la voiture", F, "la vwa.tyʁ", "car", "Nous avons <b>une petite voiture</b>.", "We have a small car."),
        Noun("sac", "le sac", M, "lə sak", "bag", "<b>Le sac</b> est lourd.", "The bag is heavy.", "The final <b>c</b> is pronounced."),
        Noun("montre", "la montre", F, "la mɔ̃tʁ", "watch (on your wrist)", "Elle a <b>une belle montre</b>.", "She has a beautiful watch."),
        Noun("stylo", "le stylo", M, "lə sti.lo", "pen", "Vous avez <b>un stylo</b> ?", "Do you have a pen?"),
        Noun(
            "argent", "l'argent", M, "laʁ.ʒɑ̃", "money", "Ils ont beaucoup <b>d'argent</b>.", "They have a lot of money.",
            "Masculine, and never plural in this sense. The final <b>t</b> is silent. After <i>beaucoup</i> comes <i>de</i> or <i>d'</i>, without an article. It also means “silver”.",
        ),
    )

    private const val VocabularyKey = "fr-v01"

    // The pictures are from Microsoft's Fluent UI Emoji (MIT licence, see THIRD_PARTY_NOTICES.md).
    private fun nounNote(noun: Noun) = LessonNote(
        "remember:$VocabularyKey:word-${noun.id}", "french-word",
        mapOf(
            "Word" to noun.word, "Gender" to noun.gender, "Meaning" to noun.meaning, "IPA" to noun.ipa,
            "Sentence" to noun.sentence, "SentenceMeaning" to noun.sentenceMeaning, "Notes" to noun.note,
        ),
        // As in lesson 01: I hear a word before I have to say it. The picture card comes a day later.
        cardOrder = listOf(Listen, SayIt),
        media = mapOf("Picture" to "lessons/$VocabularyKey/${noun.id}.png"),
    )

    private val HomeIntro = """
        <h2>La maison et la vie quotidienne</h2>
        <p>Thirty everyday nouns: things at home, food and drink, the family, and objects you use every day.
        Each one has a picture, its sound and a short sentence, with <i>être</i> or <i>avoir</i> from lesson 01 where that is natural.</p>
        <p>Tap ▶ to hear a word (🐢 plays it slowly), then say it aloud yourself.</p>

        <h3>Always learn a noun with its article</h3>
        <p>Every French noun is masculine or feminine, things too: a book is masculine, ${say("le livre")}
        and a door is feminine, ${say("la porte")} The gender decides the article, and later the adjective and the pronoun.
        Often nothing in the word tells you which it is. So don't learn <i>maison</i>; learn ${say("la maison")}
        as if it were one word. On the cards the colour of the word shows its gender: blue for masculine, red for feminine.</p>

        <h3>le, la, l', les: “the”</h3>
        <ul>
        <li><b>le</b> before a masculine noun: ${say("le livre")} (the book)</li>
        <li><b>la</b> before a feminine noun: ${say("la porte")} (the door)</li>
        <li><b>l'</b> instead of <i>le</i> or <i>la</i> before a vowel sound: ${say("l'eau")} (the water).
            Also before most words that start with h, because the h is not pronounced: ${say("l'homme")} (the man).
            A few h-words keep <i>le</i> or <i>la</i>, like <i>le héros</i> (the hero); you will meet them one by one.</li>
        <li><b>les</b> in the plural, for both genders: ${say("les livres")} ${say("les portes")}</li>
        </ul>

        <h3>un, une, des: “a” and “some”</h3>
        <ul>
        <li><b>un</b> before a masculine noun: ${say("un livre")} (a book)</li>
        <li><b>une</b> before a feminine noun: ${say("une porte")} (a door)</li>
        <li><b>des</b> in the plural, for both genders: ${say("des livres")} (books, some books).
            English often says nothing here; French needs the article: ${say("J'ai des livres.")} (I have books.)</li>
        </ul>

        <h3>Four things to notice</h3>
        <ol>
        <li><b>l' hides the gender.</b> So learn these nouns with <i>un</i> or <i>une</i> as well. In this lesson
            ${say("un‿œuf")} ${say("un‿homme")} ${say("un‿ordinateur")} are masculine, like <i>l'argent</i>.
            <i>l'eau</i> is feminine: ${say("de l'eau froide")} (cold water). $Partitive</li>
        <li><b>The plural -s is silent.</b> ${say("le livre")} and ${say("les livres")} differ only in the article.
            So listen to the article: <i>le</i> /lə/, <i>les</i> /le/.</li>
        <li><b>Liaison.</b> Before a vowel sound the <b>s</b> of <i>les</i> and <i>des</i> is pronounced /z/, and the
            <b>n</b> of <i>un</i> is heard: ${say("les‿hommes")} /le.z‿ɔm/, ${say("des‿œufs")} /de.z‿ø/, ${say("un‿homme")} /œ̃.n‿ɔm/.
            In France many speakers today say <i>un</i> with /ɛ̃/, the vowel of <i>pain</i>, instead of /œ̃/; Quebec French usually keeps /œ̃/.
            The ‿ is only a pronunciation mark; it is never written.</li>
        <li><b>A final -e is not a reliable sign of the feminine.</b> <i>le livre</i>, <i>le fromage</i>, <i>le téléphone</i> and
            <i>l'homme</i> are masculine. <i>la maison</i> and <i>l'eau</i> are feminine without it.</li>
        </ol>

        <h3>Gender hints you can trust</h3>
        <p>Only a few endings are reliable. These five are, with their main exceptions:</p>
        <ul>
        <li><b>-tion</b> and <b>-sion</b>: feminine. <i>la question</i>, <i>la nation</i>, <i>la télévision</i>.
            There is no everyday exception. This is about -tion and -sion only, not every -ion:
            <i>un avion</i> (plane), <i>un camion</i> (truck) and <i>un lion</i> are masculine.</li>
        <li><b>-ette</b>: feminine. <i>la fourchette</i> (fork), <i>la baguette</i>. Exception: <i>le squelette</i> (skeleton).</li>
        <li><b>-ment</b>: masculine. <i>le moment</i>, <i>un appartement</i>, <i>le médicament</i> (medicine).
            Exception: <i>la jument</i> (mare).</li>
        <li><b>-age</b>: masculine. <i>le fromage</i>, <i>le garage</i>, <i>le voyage</i> (trip). Exceptions, six short words:
            <i>la page</i>, <i>la plage</i> (beach), <i>une image</i>, <i>la cage</i>, <i>la nage</i> (swimming), <i>la rage</i>.</li>
        <li><b>-eau</b>: masculine. <i>le gâteau</i>, <i>le bateau</i> (boat), <i>le bureau</i> (desk, office).
            Exceptions: <i>l'eau</i> (feminine) and <i>la peau</i> (skin).</li>
        </ul>
        <p>When none of these applies, the article you learned with the noun is the only guide.</p>

        <h3>The cards</h3>
        <ul>
        <li><b>Listen:</b> you hear the word and say what it means.</li>
        <li><b>Picture:</b> a day later you see the picture and say the French word aloud, with its article.</li>
        </ul>
        <p>You can replace any picture with your own photo: while studying, open ⋮ and “Edit note”, then use
        “Camera” or “Gallery” under the picture.</p>
    """.trimIndent()

    val MaisonVieQuotidienne = Lesson(
        key = VocabularyKey,
        // 1 (2026-12-01): checked twice before it shipped; the second reading sharpened the notes and the
        // wording about h, -ion and the endings.
        // 2 (2026-12-01, after a second reviewer): la clé no longer stands among the words without a final -e,
        // un may be /ɛ̃/, du / de la / de l' explained on the two cards that use them, ville and mille next to fille.
        // 3 (2026-12-01): the same note on du / de la / de l' in point 1 of the introduction (de l'eau froide).
        // 4 (2026-12-08, after the reviewer of lessons 02 to 04): un with /ɛ̃/ mostly in France; Quebec French keeps /œ̃/.
        version = 4,
        deckName = "Français::Vocabulaire::01 La maison et la vie quotidienne",
        language = DeckLanguage.French,
        intro = HomeIntro,
        notes = HomeNouns.map(::nounNote),
    )

    // ---------------------------------------------------------------- Grammaire 02: -er verbs in the present, and ne … pas

    private const val VerbsKey = "fr-g02"
    private fun verbsGuid(part: String) = "remember:$VerbsKey:$part"

    /**
     * An ending like "-ent" must not break after its hyphen at the end of a line, so the hyphen that starts a
     * word becomes a non-breaking one (U+2011), which looks the same. Only for the lesson's explanations: no
     * French that is read aloud starts with a hyphen.
     */
    private fun keepEndings(html: String) = html.replace(Regex("""(?<=[\s>(])-(?=\p{L})"""), "\u2011")
    private fun keepEndings(fields: Map<String, String>) = fields.mapValues { (_, value) -> keepEndings(value) }

    /** The model verb: only in the introduction's table. "il parle" and "ils parlent" sound the same, so no cards. */
    private val Parler = listOf(
        Form("parler-je", "je parle", "ʒə paʁl", "I speak"),
        Form("parler-tu", "tu parles", "ty paʁl", "you speak", gloss = "you speak (informal)"),
        Form("parler-il", "il parle", "il paʁl", "he speaks"),
        Form("parler-elle", "elle parle", "ɛl paʁl", "she speaks"),
        Form("parler-on", "on parle", "ɔ̃ paʁl", "we speak", gloss = "we speak (everyday)"),
        Form("parler-nous", "nous parlons", "nu paʁ.lɔ̃", "we speak"),
        Form("parler-vous", "vous parlez", "vu paʁ.le", "you speak", gloss = "you speak (polite or plural)"),
        Form("parler-ils", "ils parlent", "il paʁl", "they speak", gloss = "they speak (masculine)"),
        Form("parler-elles", "elles parlent", "ɛl paʁl", "they speak", gloss = "they speak (feminine)"),
    )

    /** The forms to learn: a verb that starts with a vowel, so every form sounds different (elision, liaison, enchaînement). */
    private val Aimer = listOf(
        Form("aimer-je", "j'aime", "ʒɛm", "I like", "Elision: <i>je</i> + <i>aime</i> → <b>j'aime</b>. With a person it means “love”: <i>Je t'aime.</i> (I love you.)"),
        Form(
            "aimer-tu", "tu aimes", "ty ɛm", "you like (to one person you know well)",
            "The <b>-s</b> is silent: /ty ɛm/. <i>tu</i> keeps its <b>u</b> before a vowel (in casual speech you may hear <i>t'aimes</i>).",
            gloss = "you like (informal)",
        ),
        Form("aimer-il", "il aime", "il ɛm", "he likes", "Enchaînement: the <b>l</b> joins the vowel, [i.lɛm]. Compare <i>ils‿aiment</i> /il.z‿ɛm/, they like."),
        Form("aimer-elle", "elle aime", "ɛl ɛm", "she likes", "Enchaînement: [ɛ.lɛm]. Compare <i>elles‿aiment</i> /ɛl.z‿ɛm/, they like."),
        Form("aimer-on", "on aime", "ɔ̃.n‿ɛm", "we like (everyday speech, with <i>on</i>)", "Liaison: on‿aime, the <b>n</b> is pronounced.", gloss = "we like (everyday)"),
        Form("aimer-nous", "nous aimons", "nu.z‿ɛ.mɔ̃", "we like (with <i>nous</i>)", "Liaison: nous‿aimons, the <b>s</b> of <i>nous</i> sounds /z/.", gloss = "we like"),
        Form(
            "aimer-vous", "vous aimez", "vu.z‿ɛ.me", "you like (polite, or to several people)",
            "Liaison: vous‿aimez, the <b>s</b> of <i>vous</i> sounds /z/. The <b>-ez</b> sounds /e/, like the <b>-er</b> of <i>aimer</i>.",
            gloss = "you like (polite or plural)",
        ),
        Form(
            "aimer-ils", "ils aiment", "il.z‿ɛm", "they like (men, or a mixed group)",
            "Liaison: ils‿aiment, with /z/. The <b>-ent</b> is silent. Compare <i>il aime</i> [i.lɛm], he likes.", gloss = "they like (masculine)",
        ),
        Form(
            "aimer-elles", "elles aiment", "ɛl.z‿ɛm", "they like (women)",
            "Liaison: elles‿aiment, with /z/. The <b>-ent</b> is silent. Compare <i>elle aime</i> [ɛ.lɛm], she likes.", gloss = "they like (feminine)",
        ),
    )

    /** A word with an example sentence (the word in bold) and its meaning, and a note. [id] has no accents. */
    private class ExampleWord(
        val id: String, val word: String, val ipa: String, val meaning: String, val sentence: String, val sentenceMeaning: String, val note: String = "",
    )

    // The French that is read aloud says times and prices in words. The notes write them as French Canada does,
    // 17 h and 3,75 $, with a non-breaking space before h and $.
    private val ErVerbs = listOf(
        ExampleWord(
            "parler", "parler", "paʁ.le", "to speak, to talk", "On <b>parle</b> français au Québec.", "People speak French in Quebec.",
            "Here <i>on</i> means “people” in general. Usually no article between <i>parler</i> and a language: <i>je parle français</i>.",
        ),
        ExampleWord(
            "habiter", "habiter", "a.bi.te", "to live (in a place)", "J'<b>habite</b> dans un appartement.", "I live in an apartment.",
            "The <b>h</b> is silent: <i>j'habite</i>, and with a liaison <i>nous‿habitons</i> /nu.z‿a.bi.tɔ̃/.",
        ),
        ExampleWord(
            "travailler", "travailler", "tʁa.va.je", "to work", "Je <b>travaille</b> de neuf heures à dix-sept heures.", "I work from 9 to 5.",
            "<b>-ill-</b> sounds /j/: <i>je travaille</i> /ʒə tʁa.vaj/. Times use the 24-hour clock: <i>dix-sept heures</i> (17\u00A0h) is 5 p.m. " +
                "In <i>neuf heures</i> the f sounds /v/.",
        ),
        ExampleWord(
            "etudier", "étudier", "e.ty.dje", "to study", "Il <b>étudie</b> le français le soir.", "He studies French in the evening.",
            "The <b>i</b> stays in every form: <i>nous‿étudions</i>, <i>vous‿étudiez</i>. " +
                "After <i>étudier</i> a language takes <i>le</i>; after <i>parler</i> it usually doesn't.",
        ),
        ExampleWord(
            "manger", "manger", "mɑ̃.ʒe", "to eat", "Tu <b>manges</b> avec nous\u00A0?", "Are you eating with us?",
            "In the <i>nous</i> form an <b>e</b> keeps the g soft, /ʒ/: <i>nous mangeons</i>.",
        ),
        ExampleWord(
            "ecouter", "écouter", "e.ku.te", "to listen (to)", "J'<b>écoute</b> la radio dans la voiture.", "I listen to the radio in the car.",
            "No word for “to”: <i>écouter la radio</i>, <i>écouter le professeur</i>.",
        ),
        ExampleWord(
            "regarder", "regarder", "ʁə.ɡaʁ.de", "to watch, to look at", "Ils <b>regardent</b> le hockey à la télé.", "They're watching hockey on TV.",
            "The <b>-ent</b> is silent: /il ʁə.ɡaʁd/. No word for “at”: <i>regarder la carte</i>, to look at the map.",
        ),
        ExampleWord(
            "chercher", "chercher", "ʃɛʁ.ʃe", "to look for", "Nous <b>cherchons</b> un appartement.", "We're looking for an apartment.",
            "No word for “for”: <i>chercher un appartement</i>.",
        ),
        ExampleWord(
            "commencer", "commencer", "kɔ.mɑ̃.se", "to start, to begin", "Le film <b>commence</b> à vingt heures.", "The movie starts at 8 p.m.",
            "In the <i>nous</i> form <b>ç</b> keeps the /s/ sound: <i>nous commençons</i>.",
        ),
        ExampleWord(
            "couter", "coûter", "ku.te", "to cost", "Le billet <b>coûte</b> trois dollars.", "The ticket costs three dollars.",
            "Prices in French Canada are written 3\u00A0$ or 3,75\u00A0$: the $ after the amount, a comma before the cents.",
        ),
    )

    private const val NotAfterNe = "After a negative verb, <i>un</i>, <i>une</i> and <i>des</i> become <i>de</i>: " +
        "<i>J'ai une voiture.</i> → <i>Je n'ai pas de voiture.</i>"

    private val ErSentences = listOf(
        Sentence("present-je", "Je {{c1::parle}} français et anglais.", "I speak French and English."),
        Sentence("present-tu", "Tu {{c1::habites}} à Montréal\u00A0?", "Do you live in Montreal?", "<i>à</i> before a city: <i>à Montréal</i>, <i>à Toronto</i>."),
        Sentence("present-elle", "Elle {{c1::travaille}} dans un hôpital.", "She works in a hospital.", "Liaison: un‿hôpital /œ̃.n‿ɔ.pi.tal/; the h is silent."),
        Sentence(
            "present-on", "On {{c1::reste}} à la maison ce soir.", "We're staying home tonight.",
            "<i>rester</i> means “to stay”, not “to rest” (that is <i>se reposer</i>).",
        ),
        Sentence("present-nous", "Nous {{c1::mangeons}} à midi.", "We eat at noon.", "<i>nous mangeons</i>: the <b>e</b> keeps the g soft, /ʒ/."),
        Sentence("present-vous", "Vous {{c1::parlez}} anglais\u00A0?", "Do you speak English?", "<b>-ez</b> sounds /e/: /vu paʁ.le/."),
        Sentence(
            "present-ils", "Ils {{c1::parlent}} trop vite.", "They speak too fast.",
            "The <b>-ent</b> is silent: <i>ils parlent</i> sounds exactly like <i>il parle</i>.",
        ),
        Sentence(
            "present-magasins", "Les magasins {{c1::ferment}} à vingt et une heures.", "The stores close at 9 p.m.",
            "<i>vingt et une heures</i> (21\u00A0h) is 9 p.m., on the 24-hour clock. <i>une</i>, because <i>heure</i> is feminine.",
        ),
        Sentence(
            "present-autobus", "L'autobus {{c1::arrive}} à huit heures quinze.", "The bus arrives at 8:15.",
            "Written 8\u00A0h\u00A015. In Quebec people often say <i>l'autobus</i>; in France, <i>le bus</i>.",
        ),
        Sentence(
            "present-enfants", "Les enfants {{c1::jouent}} au hockey.", "The children play hockey.",
            "<i>jouer au</i> + a sport: <i>jouer au hockey</i>, <i>jouer au soccer</i>. Liaison: les‿enfants /le.z‿ɑ̃.fɑ̃/.",
        ),
        Sentence(
            "present-depuis", "J'{{c1::habite}} à Toronto depuis deux ans.", "I've been living in Toronto for two years.",
            "With <i>depuis</i>, French uses the present for something that started in the past and still goes on. Liaison: deux‿ans /dø.z‿ɑ̃/.",
        ),
        Sentence("negation-ne-pas", "Je {{c1::ne}} parle {{c1::pas}} espagnol.", "I don't speak Spanish.", "<i>ne</i> before the verb, <i>pas</i> after it."),
        Sentence("negation-n", "Il {{c1::n'aime pas}} le froid.", "He doesn't like the cold.", "<i>ne</i> becomes <i>n'</i> before a vowel."),
        Sentence(
            "negation-nous", "Nous {{c1::n'habitons pas}} à Québec.", "We don't live in Quebec City.",
            "No liaison here: <i>n'</i> stands between <i>nous</i> and the verb, /nu na.bi.tɔ̃ pa/. <i>à Québec</i> is the city; <i>au Québec</i>, the province.",
        ),
        Sentence(
            "negation-dimanche", "Elle {{c1::ne travaille pas}} le dimanche.", "She doesn't work on Sundays.",
            "<i>le dimanche</i>, with <i>le</i>: on Sundays, every Sunday.",
        ),
        Sentence("negation-de", "Je n'ai pas {{c1::de}} voiture.", "I don't have a car.", NotAfterNe),
        Sentence(
            "negation-le", "Je n'aime pas {{c1::le}} café.", "I don't like coffee.",
            "<i>le</i>, <i>la</i>, <i>l'</i> and <i>les</i> don't change after a negative verb; only <i>un</i>, <i>une</i> and <i>des</i> become <i>de</i>.",
        ),
    )

    private fun aimerNote(form: Form) = LessonNote(
        verbsGuid("form-${form.id}"), "french-word",
        keepEndings(mapOf("Word" to form.french, "Meaning" to form.meaning, "IPA" to form.ipa, "Notes" to form.note)),
        cardOrder = listOf(Listen, SayIt),
    )

    private fun verbNote(verb: ExampleWord) = LessonNote(
        verbsGuid("verb-${verb.id}"), "french-word",
        keepEndings(
            mapOf(
                "Word" to verb.word, "Meaning" to verb.meaning, "IPA" to verb.ipa,
                "Sentence" to verb.sentence, "SentenceMeaning" to verb.sentenceMeaning, "Notes" to verb.note,
            ),
        ),
        cardOrder = listOf(Listen, SayIt),
    )

    private fun verbSentenceNote(sentence: Sentence) = LessonNote(
        verbsGuid("cloze-${sentence.id}"), "cloze",
        keepEndings(mapOf("Text" to sentence.french, "Meaning" to sentence.meaning, "Extra" to sentence.extra)),
    )

    /** Singular or plural: the same verb, told apart only by the liaison of the plural. */
    private fun numberPair(id: String, singular: String, singularMeaning: String, plural: String, pluralMeaning: String, note: String) = LessonNote(
        verbsGuid("pair-$id"), "minimal-pair",
        keepEndings(mapOf("WordA" to singular, "MeaningA" to singularMeaning, "WordB" to plural, "MeaningB" to pluralMeaning, "Note" to note)),
    )

    private val AimePair = numberPair(
        "il-aime", "il aime", "he likes", "ils aiment", "they like",
        "<i>il aime</i> [i.lɛm]: the <b>l</b> joins the vowel. <i>ils‿aiment</i> /il.z‿ɛm/: the liaison gives /z/. " +
            "With a verb that starts with a consonant you can't hear the difference: <i>il parle</i>, <i>ils parlent</i>.",
    )
    private val HabitePair = numberPair(
        "elle-habite", "elle habite", "she lives", "elles habitent", "they live (women)",
        "<i>elle habite</i> [ɛ.la.bit]: the <b>l</b> joins the vowel, and the h is silent. <i>elles‿habitent</i> /ɛl.z‿a.bit/: the liaison gives /z/.",
    )

    /**
     * A sentence and its play buttons: a long sentence may wrap between words, and its last word stays with the
     * buttons. A short one stays whole, like a phrase.
     */
    private fun saySentence(french: String): String {
        val words = french.split(' ')
        if (words.size <= 3) return say(french)
        val head = words.dropLast(1).joinToString(" ") { "<span class=\"fr word\">$it</span>" }
        return "$head <span class=\"say\"><span class=\"fr\">${words.last()}</span> [tts fr_FR:$french]</span>"
    }

    private val VerbsIntro = """
        <h2>-er verbs in the present tense, and ne … pas</h2>
        <p>Most French verbs end in <b>-er</b>: <i>parler</i> (to speak), <i>aimer</i> (to like), <i>habiter</i> (to live).
        Almost all of them are regular: learn one, and you know them all. The one exception, <i>aller</i> (to go), comes in a later lesson.</p>
        <p>Tap ▶ to hear a form (🐢 plays it slowly), then say it aloud yourself.</p>

        <h3>parler: to speak</h3>
        <p>Take away <b>-er</b> and add the endings <b>-e, -es, -e, -ons, -ez, -ent</b>.</p>
        <table class="forms">${Parler.joinToString("") { row(it) }}</table>

        <h3>aimer: to like, to love</h3>
        <p>The same endings. <i>aimer</i> starts with a vowel, so <i>je</i> becomes <i>j'</i> and the pronoun joins the verb.</p>
        <table class="forms">${Aimer.joinToString("") { row(it) }}</table>

        <h3>Six things to notice</h3>
        <ol>
        <li><b>Three endings are silent.</b> <b>-e</b>, <b>-es</b> and <b>-ent</b> are not pronounced, so the verb sounds the same
            in seven of the nine forms: ${say("je parle")} ${say("tu parles")} ${say("ils parlent")} all end in /paʁl/.
            Only ${say("nous parlons")} and ${say("vous parlez")} have an ending you can hear; <b>-ez</b> sounds like the <b>-er</b> of <i>parler</i>.
            Never pronounce the <b>-ent</b> of a verb. In nouns and adverbs it is heard, as /ɑ̃/: <i>l'argent</i> (money), <i>souvent</i> (often).</li>
        <li><b>il parle or ils parlent?</b> They sound exactly the same, /il paʁl/; only the context tells.
            With a verb that starts with a vowel the liaison tells you: ${say("il aime")} [i.lɛm], ${say("ils‿aiment")} /il.z‿ɛm/.</li>
        <li><b>Elision and liaison</b> work as with <i>avoir</i> in lesson 01. Before a vowel or a silent h, <i>je</i> becomes <i>j'</i>:
            ${say("j'aime")} ${say("j'habite")} ${say("j'écoute")} After <i>nous</i>, <i>vous</i>, <i>ils</i> and <i>elles</i>,
            before a vowel or a silent h, the <b>s</b> sounds /z/: ${say("nous‿aimons")} ${say("vous‿habitez")} ${say("elles‿écoutent")}
            And the <b>n</b> of <i>on</i> is heard: ${say("on‿aime")}</li>
        <li><b>A spelling change in the nous form.</b> ${say("nous mangeons")} keeps an <b>e</b> so that the g stays soft, /ʒ/.
            ${say("nous commençons")} has a <b>ç</b> so that the c stays /s/. The sound doesn't change, and the other forms are regular:
            <i>je mange</i>, <i>je commence</i>. A few verbs change an accent or a letter in more forms, like ${say("j'achète")}
            (from <i>acheter</i>, to buy); a later lesson covers them.</li>
        <li><b>One present for several English tenses.</b> ${saySentence("Je travaille.")} means “I work” and “I'm working”.
            With <i>depuis</i> it means “I have been …ing”: ${saySentence("J'habite à Toronto depuis deux ans.")} (I've been living in Toronto for two years.)</li>
        <li><b>aimer: like or love.</b> With things and activities it means “like”: ${saySentence("J'aime le café.")}
            With a person it means “love”: ${saySentence("Je t'aime.")} To say that you like a person, add <i>bien</i>:
            ${saySentence("J'aime bien mes collègues.")} (I like my colleagues.)</li>
        </ol>

        <h3>ne … pas: not</h3>
        <p><b>ne</b> goes before the verb and <b>pas</b> after it: ${saySentence("Je parle anglais.")} → ${saySentence("Je ne parle pas anglais.")}</p>
        <ul>
        <li>Before a vowel or a silent h, <i>ne</i> becomes <b>n'</b>: ${saySentence("Je n'aime pas le froid.")} ${saySentence("Il n'habite pas ici.")}</li>
        <li>The same with <i>être</i> and <i>avoir</i>: ${saySentence("Je ne suis pas fatigué.")} ${saySentence("Je n'ai pas faim.")}</li>
        <li>After a negative verb, <b>un</b>, <b>une</b> and <b>des</b> become <b>de</b> (<b>d'</b> before a vowel):
            ${saySentence("J'ai une voiture.")} → ${saySentence("Je n'ai pas de voiture.")} ${saySentence("Il a des enfants.")} → ${saySentence("Il n'a pas d'enfants.")}
            <b>le</b>, <b>la</b>, <b>l'</b> and <b>les</b> don't change: ${saySentence("Je n'aime pas le café.")}
            And after <i>être</i> nothing changes: ${saySentence("Ce n'est pas un problème.")} (It's not a problem.)</li>
        <li>In everyday speech the <i>ne</i> is often left out: ${saySentence("Je parle pas anglais.")} You will hear this all the time, in Quebec too.
            Understand it, but write <i>ne</i>, and say it when you speak carefully, in an exam for example.</li>
        </ul>

        <h3>The cards</h3>
        <ul>
        <li><b>Listen:</b> you hear a form or a verb and say what it means.</li>
        <li><b>Say it:</b> a day later you see the English and say the French aloud before you look.</li>
        <li><b>Singular or plural?</b> you hear <i>il aime</i> or <i>ils aiment</i> (and <i>elle habite</i> or <i>elles habitent</i>) and pick the one you heard.</li>
        <li><b>Fill the gap:</b> a short sentence with a verb, or <i>ne … pas</i>, missing.</li>
        </ul>
    """.trimIndent()

    val VerbesEnEr = Lesson(
        key = VerbsKey,
        // 1 (2026-12-08): before the owner's reviewer.
        // 2 (2026-12-08, after the reviewer): the times in the French sentences said in words; the liaison /z/ only before a vowel.
        version = 2,
        // Short enough for Home to show it whole on two lines.
        deckName = "Français::Grammaire::02 Les verbes en -er + ne … pas",
        language = DeckLanguage.French,
        intro = keepEndings(VerbsIntro),
        // The forms of aimer and the pair that needs both il aime and ils aiment; the verbs, the second pair right after
        // habiter; then the sentences, the negative ones last.
        notes = Aimer.flatMap { form -> listOf(aimerNote(form)) + if (form.id == "aimer-ils") listOf(AimePair) else emptyList() } +
            ErVerbs.flatMap { verb -> listOf(verbNote(verb)) + if (verb.id == "habiter") listOf(HabitePair) else emptyList() } +
            ErSentences.map(::verbSentenceNote),
    )

    // ---------------------------------------------------------------- Vocabulaire 02: numbers, the time, the days and prices

    private const val NumbersKey = "fr-v02"
    private fun numbersGuid(part: String) = "remember:$NumbersKey:$part"

    // Everything read aloud is written in words: "4,99 $" would be read as "quatre virgule quatre-vingt-dix-neuf".
    // The digits are in the meanings and the notes.

    /** The numbers that get cards. The meaning is the number in digits, so "Say it" shows the digits. */
    private val Numbers = listOf(
        Form(
            "1", "un", "œ̃", "1",
            "Before a feminine noun: <i>une</i> /yn/, <i>une pomme</i>. " +
                "In France many speakers say /ɛ̃/, the vowel of <i>pain</i>; Quebec French usually keeps /œ̃/.",
        ),
        Form("2", "deux", "dø", "2", "Before a vowel, a liaison with /z/: <i>deux‿ans</i> /dø.z‿ɑ̃/. Don't confuse it with <i>douze</i> /duz/, 12."),
        Form("3", "trois", "tʁwa", "3", "Before a vowel, a liaison with /z/: <i>trois‿enfants</i> /tʁwa.z‿ɑ̃.fɑ̃/."),
        Form("4", "quatre", "katʁ", "4"),
        Form("5", "cinq", "sɛ̃k", "5", "The <b>q</b> is pronounced: /sɛ̃k/."),
        Form("6", "six", "sis", "6", "/sis/ alone, /si/ before a consonant (<i>six livres</i>), /siz/ before a vowel (<i>six‿ans</i> /si.z‿ɑ̃/)."),
        Form("7", "sept", "sɛt", "7", "The <b>p</b> is silent."),
        Form("8", "huit", "ɥit", "8", "Before a consonant the <b>t</b> is often silent: <i>huit jours</i> /ɥi ʒuʁ/."),
        Form("9", "neuf", "nœf", "9", "Before <i>ans</i> and <i>heures</i> the <b>f</b> sounds /v/: <i>neuf‿ans</i> /nœ.v‿ɑ̃/, <i>neuf‿heures</i> /nœ.v‿œʁ/."),
        Form("10", "dix", "dis", "10", "Like <i>six</i>: /dis/ alone, /di/ before a consonant (<i>dix minutes</i>), /diz/ before a vowel (<i>dix‿ans</i>)."),
        Form("11", "onze", "ɔ̃z", "11"),
        Form("12", "douze", "duz", "12", "Don't confuse it with <i>deux</i> /dø/, 2."),
        Form("13", "treize", "tʁɛz", "13", "Don't confuse it with <i>seize</i> /sɛz/, 16."),
        Form("14", "quatorze", "ka.tɔʁz", "14"),
        Form("15", "quinze", "kɛ̃z", "15"),
        Form("16", "seize", "sɛz", "16", "Don't confuse it with <i>treize</i> /tʁɛz/, 13. After 16 comes 10 + 7, <i>dix-sept</i> (17), then <i>dix-huit</i> (18) and <i>dix-neuf</i> (19)."),
        Form("20", "vingt", "vɛ̃", "20", "The <b>g</b> and the <b>t</b> are silent, but the t is heard from 21 to 29: <i>vingt-deux</i> /vɛ̃t.dø/."),
        Form("30", "trente", "tʁɑ̃t", "30"),
        Form("40", "quarante", "ka.ʁɑ̃t", "40"),
        Form("50", "cinquante", "sɛ̃.kɑ̃t", "50"),
        Form("60", "soixante", "swa.sɑ̃t", "60", "The <b>x</b> sounds /s/."),
        Form(
            "70", "soixante-dix", "swa.sɑ̃t.dis", "70",
            "60 + 10. Then 60 + 11 and so on: <i>soixante et onze</i> (71), <i>soixante-douze</i> (72) … <i>soixante-dix-neuf</i> (79).",
        ),
        Form("80", "quatre-vingts", "ka.tʁə.vɛ̃", "80", "4 × 20. It loses its <b>s</b> when another number follows: <i>quatre-vingt-un</i> (81), without <i>et</i>."),
        Form("90", "quatre-vingt-dix", "ka.tʁə.vɛ̃.dis", "90", "80 + 10: <i>quatre-vingt-onze</i> (91) … <i>quatre-vingt-dix-neuf</i> (99)."),
        Form("100", "cent", "sɑ̃", "100", "<i>deux cents</i> (200) has an s, but not when a number follows: <i>deux cent cinquante</i> (250)."),
        Form(
            "1000", "mille", "mil", "1\u00A0000",
            "Never an s: <i>deux mille</i>. Written with a space: 1\u00A0000, 2\u00A0500. A year: <i>deux mille vingt-six</i> (2026).",
        ),
    )

    /** The introduction's first table: 0 to 20, with the three that are built from ten. */
    private val ZeroToTwenty = listOf(Form("0", "zéro", "ze.ʁo", "0")) + Numbers.take(16) +
        listOf(Form("17", "dix-sept", "di.sɛt", "17"), Form("18", "dix-huit", "di.zɥit", "18"), Form("19", "dix-neuf", "diz.nœf", "19")) +
        Numbers.first { it.id == "20" }
    private val Tens = Numbers.dropWhile { it.id != "30" }

    private const val Weekend = "The weekend is <i>le week-end</i>; in Quebec people often say <i>la fin de semaine</i>."
    private val Days = listOf(
        Noun(
            "lundi", "lundi", M, "lœ̃.di", "Monday", "Le magasin est fermé le <b>lundi</b>.", "The store is closed on Mondays.",
            "Days are masculine and have no capital letter. <i>le lundi</i> = on Mondays, every Monday. " +
                "In France many speakers say /lɛ̃.di/; Quebec French usually keeps /lœ̃.di/.",
        ),
        Noun(
            "mardi", "mardi", M, "maʁ.di", "Tuesday", "J'ai un cours de français <b>mardi</b>.", "I have a French class on Tuesday.",
            "Without <i>le</i>: this Tuesday, the next one.",
        ),
        Noun("mercredi", "mercredi", M, "mɛʁ.kʁə.di", "Wednesday", "On mange au restaurant <b>mercredi</b> soir.", "We're eating at a restaurant on Wednesday evening."),
        Noun(
            "jeudi", "jeudi", M, "ʒø.di", "Thursday", "Le <b>jeudi</b>, je travaille à la maison.", "On Thursdays, I work from home.",
            "<b>eu</b> is /ø/, as in <i>deux</i>.",
        ),
        Noun("vendredi", "vendredi", M, "vɑ̃.dʁə.di", "Friday", "<b>Vendredi</b>, on regarde un film.", "On Friday, we're watching a movie."),
        Noun(
            "samedi", "samedi", M, "sam.di", "Saturday", "Le <b>samedi</b>, les enfants jouent au hockey.", "On Saturdays, the children play hockey.",
            "The <b>e</b> in the middle is silent: /sam.di/. $Weekend",
        ),
        Noun("dimanche", "dimanche", M, "di.mɑ̃ʃ", "Sunday", "La pharmacie est ouverte le <b>dimanche</b>.", "The pharmacy is open on Sundays.", Weekend),
    )

    private val NumberSentences = listOf(
        Sentence(
            "time-14h30", "Il est {{c1::quatorze}} heures trente.", "It's 2:30 p.m. (14\u00A0h\u00A030)",
            "Written 14\u00A0h\u00A030. In conversation people also say <i>deux heures et demie</i> (de l'après-midi).",
        ),
        Sentence("time-9h", "Le magasin ouvre à {{c1::neuf}} heures.", "The store opens at 9 a.m.", "<i>neuf‿heures</i>: the f sounds /v/, /nœ.v‿œʁ/."),
        Sentence(
            "time-21h", "La pharmacie ferme à {{c1::vingt et une}} heures.", "The pharmacy closes at 9 p.m. (21\u00A0h)",
            "<i>heure</i> is feminine, so 21\u00A0h is <i>vingt et une heures</i>.",
        ),
        Sentence(
            "time-11h15", "Mon rendez-vous est à {{c1::onze}} heures et quart.", "My appointment is at a quarter past eleven (11\u00A0h\u00A015).",
            "<i>et quart</i> = a quarter past; <i>et demie</i> = half past; <i>moins le quart</i> = a quarter to (in Quebec often <i>moins quart</i>).",
        ),
        Sentence("time-midi", "Il est {{c1::midi}}.", "It's noon.", "<i>midi</i> = noon, 12\u00A0h; <i>minuit</i> = midnight."),
        Sentence("time-minutes", "L'autobus arrive dans {{c1::dix}} minutes.", "The bus comes in ten minutes.", "/di mi.nyt/: before a consonant the x of <i>dix</i> is silent."),
        Sentence(
            "price-2-50", "Le café coûte {{c1::deux}} dollars cinquante.", "The coffee costs $2.50 (2,50\u00A0$).",
            "Say the dollars, then the cents. Written 2,50\u00A0$: a comma, then the $ after the amount.",
        ),
        Sentence(
            "price-19-99", "Le livre coûte {{c1::dix-neuf}} dollars quatre-vingt-dix-neuf.", "The book costs $19.99 (19,99\u00A0$).",
            "<i>dix-neuf</i> /diz.nœf/: the x sounds /z/.",
        ),
        Sentence(
            "price-75", "Ça fait {{c1::soixante-quinze}} dollars.", "That comes to $75 (75\u00A0$).",
            "<i>soixante-quinze</i> = 60 + 15. <i>Ça fait …</i> = That comes to … (at the checkout).",
        ),
        Sentence(
            "price-1000", "L'appartement coûte {{c1::mille}} dollars par mois.", "The apartment costs $1,000 a month (1\u00A0000\u00A0$).",
            "Written with a space between the thousands: 1\u00A0000\u00A0$.",
        ),
        Sentence(
            "age-21", "J'ai {{c1::vingt et un}} ans.", "I'm 21.",
            "21, 31, 41, 51 and 61 take <i>et</i>: <i>vingt et un</i>, <i>trente et un</i>. For your age, French uses <i>avoir</i> (lesson 01). Liaison: un‿ans /œ̃.n‿ɑ̃/.",
        ),
        Sentence("age-71", "Ma grand-mère a {{c1::soixante et onze}} ans.", "My grandmother is 71.", "71 = 60 + 11, with <i>et</i>. 72 = <i>soixante-douze</i>."),
        Sentence("age-80", "Mon grand-père a {{c1::quatre-vingts}} ans.", "My grandfather is 80.", "80 has an s; 81, <i>quatre-vingt-un</i>, doesn't. Liaison: quatre-vingts‿ans, with /z/."),
        Sentence(
            "phone-514", "L'indicatif de Montréal, c'est le {{c1::cinq un quatre}}.", "Montreal's area code is 514.",
            "Area codes are read digit by digit.",
        ),
        Sentence("day-today", "On est {{c1::mardi}} aujourd'hui.", "Today is Tuesday.", "<i>On est</i> + a day: it's … today."),
    )

    private fun numberNote(form: Form) = LessonNote(
        numbersGuid("number-${form.id}"), "french-word",
        mapOf("Word" to form.french, "Meaning" to form.meaning, "IPA" to form.ipa, "Notes" to form.note),
        cardOrder = listOf(Listen, SayIt),
    )

    private fun dayNote(day: Noun) = LessonNote(
        numbersGuid("day-${day.id}"), "french-word",
        mapOf(
            "Word" to day.word, "Gender" to day.gender, "Meaning" to day.meaning, "IPA" to day.ipa,
            "Sentence" to day.sentence, "SentenceMeaning" to day.sentenceMeaning, "Notes" to day.note,
        ),
        cardOrder = listOf(Listen, SayIt),
    )

    private fun numberSentenceNote(sentence: Sentence) = LessonNote(
        numbersGuid("cloze-${sentence.id}"), "cloze",
        mapOf("Text" to sentence.french, "Meaning" to sentence.meaning, "Extra" to sentence.extra),
    )

    /** Two numbers that are easy to mix up by ear. */
    private fun earPair(id: String, a: Form, b: Form, note: String) = LessonNote(
        numbersGuid("pair-$id"), "minimal-pair",
        mapOf("WordA" to a.french, "MeaningA" to a.meaning, "WordB" to b.french, "MeaningB" to b.meaning, "Note" to note),
    )

    private fun number(id: String) = Numbers.first { it.id == id }
    private val DeuxDouze = earPair(
        "deux-douze", number("2"), number("12"),
        "<i>deux</i> /dø/ ends in a vowel; <i>douze</i> /duz/ ends in /z/ and has the /u/ of <i>tout</i>.",
    )
    private val TreizeSeize = earPair("treize-seize", number("13"), number("16"), "<i>treize</i> /tʁɛz/ starts with /tʁ/; <i>seize</i> /sɛz/ with /s/.")

    private val NumbersIntro = """
        <h2>Numbers, the time, the days and prices</h2>
        <p>Numbers are everywhere in daily life and in TEF listening: prices, times, ages, phone numbers.
        Learn 0 to 20 and the tens by heart; the other numbers are built from them.</p>
        <p>Tap ▶ to hear a number (🐢 plays it slowly), then say it aloud yourself.</p>

        <h3>0 to 20</h3>
        <table class="forms">${ZeroToTwenty.joinToString("") { row(it) }}</table>

        <h3>The tens, 100 and 1000</h3>
        <table class="forms">${Tens.joinToString("") { row(it) }}</table>

        <h3>Building the other numbers</h3>
        <ol>
        <li><b>21, 31, 41, 51 and 61 take <i>et</i>:</b> ${say("vingt et un")} ${say("trente et un")}
            The others take a hyphen: ${say("vingt-deux")} ${say("trente-cinq")} ${say("quarante-huit")}</li>
        <li><b>70 to 79 count on from 60:</b> 60 + 10, 60 + 11 and so on. ${say("soixante-dix")} (70) ${say("soixante et onze")} (71)
            ${say("soixante-quinze")} (75)</li>
        <li><b>80 is 4 × 20, and 90 is 80 + 10:</b> ${say("quatre-vingts")} (80) ${say("quatre-vingt-un")} (81, without <i>et</i>)
            ${say("quatre-vingt-dix")} (90) ${say("quatre-vingt-dix-neuf")} (99). In Belgium and Switzerland you may hear
            <i>septante</i> (70) and <i>nonante</i> (90); not in Canada or France.</li>
        <li><b>100 and 1000:</b> ${say("deux cents")} (200) has an s, but ${say("deux cent cinquante")} (250) doesn't: the s stays only at the end.
            <i>mille</i> never takes an s: ${say("deux mille vingt-six")} (2026).</li>
        <li><b>Writing numbers:</b> a space between the thousands and a comma for decimals: 1${"\u00A0"}000, 2,5.</li>
        <li><b>Some numbers change their sound.</b> <i>six</i> and <i>dix</i> are /sis/ and /dis/ alone, /si/ and /di/ before a consonant,
            and /siz/ and /diz/ with a liaison: ${say("six livres")} ${say("dix‿ans")} The f of <i>neuf</i> sounds /v/ before <i>ans</i>
            and <i>heures</i>: ${say("neuf‿heures")}</li>
        </ol>

        <h3>The time</h3>
        <p>${saySentence("Quelle heure est-il\u00A0?")} (What time is it?) ${saySentence("Il est quatorze heures trente.")} (It's 2:30 p.m.)</p>
        <ul>
        <li>Timetables, stores and the TEF use the 24-hour clock, written with <b>h</b>: 9${"\u00A0"}h, 14${"\u00A0"}h${"\u00A0"}30, 21${"\u00A0"}h.</li>
        <li>In conversation people also use the 12-hour clock: ${say("deux heures et demie")} (half past two),
            ${say("onze heures et quart")} (a quarter past eleven), ${saySentence("cinq heures moins le quart")} (a quarter to five;
            in Quebec you often hear <i>moins quart</i>, without <i>le</i>),
            with <i>du matin</i>, <i>de l'après-midi</i> or <i>du soir</i> when it isn't clear.</li>
        <li><i>heure</i> is feminine: ${say("une heure")} ${saySentence("vingt et une heures")} And ${say("midi")} is noon, ${say("minuit")} midnight.</li>
        </ul>

        <h3>The days</h3>
        <p>${say("lundi")} ${say("mardi")} ${say("mercredi")} ${say("jeudi")} ${say("vendredi")} ${say("samedi")} ${say("dimanche")}</p>
        <p>The days are masculine and have no capital letter. <i>lundi</i> is “on Monday” (this one); <i>le lundi</i> is “on Mondays” (every Monday).
        The weekend is <i>le week-end</i>; in Quebec people often say ${say("la fin de semaine")}</p>

        <h3>Prices</h3>
        <p>In French Canada a price is written with a comma and the $ after it: 4,99${"\u00A0"}$. You say the dollars, then the cents:
        ${say("quatre dollars quatre-vingt-dix-neuf")} or just ${say("quatre quatre-vingt-dix-neuf")}</p>
        <ul>
        <li>To ask the price: ${say("C'est combien\u00A0?")} or ${say("Ça coûte combien\u00A0?")}</li>
        <li>At the checkout (<i>à la caisse</i>): ${saySentence("Ça fait douze dollars.")} (That comes to twelve dollars.)</li>
        <li>The price on the shelf usually doesn't include the sales taxes (in Quebec, the TPS and the TVQ); they are added at the checkout.</li>
        </ul>

        <h3>The cards</h3>
        <ul>
        <li><b>Listen:</b> you hear a number or a day and say what it means.</li>
        <li><b>Say it:</b> a day later you see the number (or the English) and say the French aloud before you look.</li>
        <li><b>Which one did you hear?</b> <i>deux</i> or <i>douze</i>, <i>treize</i> or <i>seize</i>.</li>
        <li><b>Fill the gap:</b> a time, a price, an age or a day in a short sentence.</li>
        </ul>
    """.trimIndent()

    val NombresHeuresJoursPrix = Lesson(
        key = NumbersKey,
        // 1 (2026-12-08): before the owner's reviewer.
        // 2 (2026-12-08, after the reviewer): /ɛ̃/ for un and lundi mostly in France, moins quart in Quebec, "at the checkout".
        version = 2,
        deckName = "Français::Vocabulaire::02 Nombres, heure, jours et prix",
        language = DeckLanguage.French,
        intro = NumbersIntro,
        // The numbers, each pair right after the second of its two numbers; the days; then the sentences.
        notes = Numbers.flatMap { form ->
            listOf(numberNote(form)) + when (form.id) {
                "12" -> listOf(DeuxDouze)
                "16" -> listOf(TreizeSeize)
                else -> emptyList()
            }
        } + Days.map(::dayNote) + NumberSentences.map(::numberSentenceNote),
    )

    // ---------------------------------------------------------------- Grammaire 03: asking questions

    private const val QuestionsKey = "fr-g03"
    private fun questionsGuid(part: String) = "remember:$QuestionsKey:$part"

    private const val AtTheEnd = "In everyday speech the question word often comes at the end, without <i>est-ce que</i>."

    /** The question words, each with a question that uses it. Questions use the verbs of lessons 01 and 02. */
    private val QuestionWords = listOf(
        ExampleWord("qui", "qui", "ki", "who?", "<b>Qui</b> parle anglais ici\u00A0?", "Who speaks English here?"),
        ExampleWord(
            "quoi", "quoi", "kwa", "what? (at the end of a question)", "Tu regardes <b>quoi</b>\u00A0?", "What are you watching?",
            "At the start of a question, “what” is <i>qu'est-ce que</i>. Alone, <i>Quoi\u00A0?</i> is casual; <i>Pardon\u00A0?</i> is polite.",
        ),
        ExampleWord(
            "ou", "où", "u", "where?", "<b>Où</b> est la pharmacie\u00A0?", "Where is the pharmacy?",
            "With a grave accent. Without it, <i>ou</i> means “or”; they sound the same.",
        ),
        ExampleWord(
            "quand", "quand", "kɑ̃", "when?", "<b>Quand</b> est-ce que le cours commence\u00A0?", "When does the class start?",
            "Before a vowel the d sounds /t/: quand‿est-ce que /kɑ̃.t‿ɛs.kə/.",
        ),
        ExampleWord(
            "comment", "comment", "kɔ.mɑ̃", "how?", "<b>Comment</b> ça va\u00A0?", "How are you?",
            "<i>Comment vous appelez-vous\u00A0?</i> = What is your name? (polite).",
        ),
        ExampleWord(
            "combien", "combien", "kɔ̃.bjɛ̃", "how much? how many?", "Ça coûte <b>combien</b>\u00A0?", "How much does it cost?",
            "Before a noun: <i>combien de</i>. <i>Vous avez combien d'enfants\u00A0?</i> (How many children do you have?)",
        ),
        ExampleWord(
            "pourquoi", "pourquoi", "puʁ.kwa", "why?", "<b>Pourquoi</b> est-ce que tu étudies le français\u00A0?", "Why are you studying French?",
            "The answer starts with <i>parce que</i> (because): <i>Parce que j'habite à Montréal.</i>",
        ),
        ExampleWord(
            "quel", "quel", "kɛl", "which? what? (before a noun or <i>est</i>)", "<b>Quel</b> est votre numéro de téléphone\u00A0?",
            "What is your phone number?",
            "It agrees with its noun: <i>quel</i>, <i>quelle</i>, <i>quels</i>, <i>quelles</i>, all /kɛl/. <i>Quelle heure est-il\u00A0?</i>",
        ),
        ExampleWord(
            "est-ce-que", "est-ce que", "ɛs.kə", "(starts a yes/no question)", "<b>Est-ce que</b> le magasin est ouvert\u00A0?",
            "Is the store open?",
            "It turns a sentence into a question without changing anything else. Before a vowel: <i>est-ce qu'il</i>, <i>est-ce qu'elle</i>.",
        ),
        ExampleWord(
            "qu-est-ce-que", "qu'est-ce que", "kɛs.kə", "what? (at the start of a question)", "<b>Qu'est-ce que</b> tu manges\u00A0?",
            "What are you eating?",
            "Literally “what is it that”. At the end of a question it becomes <i>quoi</i>: <i>Vous cherchez quoi\u00A0?</i>",
        ),
    )

    private val QuestionSentences = listOf(
        // Yes or no
        Sentence("oui-non-est-ce-que", "{{c1::Est-ce que}} tu parles français\u00A0?", "Do you speak French?"),
        Sentence("oui-non-qu", "{{c1::Est-ce qu'}}il habite à Toronto\u00A0?", "Does he live in Toronto?", "Before a vowel, <i>que</i> becomes <i>qu'</i>."),
        Sentence(
            "oui-non-inversion", "{{c1::Parlez}}-vous anglais\u00A0?", "Do you speak English? (formal)",
            "Inversion: the verb, a hyphen, then the subject. Formal and written; in speech people say <i>Vous parlez anglais\u00A0?</i>",
        ),
        Sentence(
            "oui-non-si", "Tu n'aimes pas le hockey\u00A0? — {{c1::Si}}, j'aime le hockey.", "Don't you like hockey? — Yes, I do.",
            "<i>si</i> = yes, as the answer to a negative question.",
        ),
        // The question word first, with est-ce que
        Sentence("mot-ou", "{{c1::Où}} est-ce que vous habitez\u00A0?", "Where do you live?"),
        Sentence(
            "mot-quand", "{{c1::Quand}} est-ce que le magasin ouvre\u00A0?", "When does the store open?",
            "Liaison: quand‿est-ce que, with /t/.",
        ),
        Sentence("mot-qu-est-ce-que", "{{c1::Qu'est-ce que}} vous cherchez\u00A0?", "What are you looking for?"),
        Sentence("mot-pourquoi", "{{c1::Pourquoi}} est-ce que le magasin est fermé\u00A0?", "Why is the store closed?"),
        // The question word at the end, in everyday speech
        Sentence("fin-ou", "Tu travailles {{c1::où}}\u00A0?", "Where do you work?", AtTheEnd),
        Sentence("fin-quoi", "Tu cherches {{c1::quoi}}\u00A0?", "What are you looking for?", "At the end, <i>que</i> becomes <i>quoi</i>."),
        Sentence("fin-quand", "Le cours commence {{c1::quand}}\u00A0?", "When does the class start?", AtTheEnd),
        Sentence("fin-combien", "Le billet d'autobus coûte {{c1::combien}}\u00A0?", "How much is the bus ticket?"),
        Sentence(
            "fin-combien-de", "Vous avez {{c1::combien}} d'enfants\u00A0?", "How many children do you have?",
            "<i>combien de</i> + a noun; <i>de</i> becomes <i>d'</i> before a vowel.",
        ),
        Sentence(
            "fin-quelle-heure", "Le film commence à {{c1::quelle}} heure\u00A0?", "What time does the movie start?",
            "<i>heure</i> is feminine, so <i>quelle</i>.",
        ),
        // Who, how, which
        Sentence("qui", "{{c1::Qui}} est ton professeur\u00A0?", "Who is your teacher?"),
        Sentence("comment", "{{c1::Comment}} ça va\u00A0? — Ça va bien, merci.", "How are you? — I'm fine, thanks."),
        Sentence(
            "quel", "{{c1::Quel}} est votre nom\u00A0?", "What is your name?",
            "On a form, <i>nom</i> is the last name and <i>prénom</i> the first name.",
        ),
        Sentence("quelle", "{{c1::Quelle}} est votre adresse\u00A0?", "What is your address?", "<i>adresse</i> is feminine, so <i>quelle</i>; it sounds the same as <i>quel</i>."),
    )

    /**
     * What to say in a situation, as in the first part of a speaking test: to a stranger, with vous. [also] holds the
     * other correct answers, shown on the back so that a correct variant doesn't feel wrong.
     */
    private class Ask(val id: String, val situation: String, val phrase: String, val note: String = "", val also: List<String> = emptyList())

    /** Another correct answer to a "What do you say?" card, and its register when it has one. */
    private fun alt(french: String, register: String = "") = "<i>$french</i>" + if (register.isEmpty()) "" else " ($register)"

    private val Asks = listOf(
        Ask(
            "repeter", "You didn't understand. Ask the person (<i>vous</i>) to repeat.", "Pouvez-vous répéter, s'il vous plaît\u00A0?",
            "<i>Pouvez-vous</i> = can you (polite). Shorter: <i>Pardon\u00A0?</i>",
            also = listOf(alt("Vous pouvez répéter, s'il vous plaît\u00A0?"), alt("Est-ce que vous pouvez répéter, s'il vous plaît\u00A0?")),
        ),
        Ask(
            "lentement", "Ask the person (<i>vous</i>) to speak more slowly.", "Pouvez-vous parler plus lentement, s'il vous plaît\u00A0?",
            also = listOf(
                alt("Vous pouvez parler plus lentement, s'il vous plaît\u00A0?"),
                alt("Est-ce que vous pouvez parler plus lentement, s'il vous plaît\u00A0?"),
            ),
        ),
        Ask(
            "comprends", "Say that you don't understand.", "Je ne comprends pas.", "<i>comprendre</i> = to understand.",
            also = listOf(alt("Je comprends pas.", "everyday")),
        ),
        Ask(
            "anglais", "Ask a stranger whether they speak English.", "Est-ce que vous parlez anglais\u00A0?",
            also = listOf(alt("Vous parlez anglais\u00A0?"), alt("Parlez-vous anglais\u00A0?", "formal")),
        ),
        Ask(
            "metro", "Stop a stranger and ask where the metro station is.", "Excusez-moi, où est la station de métro\u00A0?",
            also = listOf(alt("Pardon, où est la station de métro\u00A0?"), alt("Excusez-moi, où est le métro\u00A0?")),
        ),
        Ask(
            "banque", "Ask whether there is a bank near here.", "Est-ce qu'il y a une banque près d'ici\u00A0?",
            "<i>il y a</i> = there is, there are.",
            also = listOf(alt("Il y a une banque près d'ici\u00A0?")),
        ),
        Ask(
            "heure", "Ask what time the pharmacy closes.", "À quelle heure est-ce que la pharmacie ferme\u00A0?",
            also = listOf(alt("La pharmacie ferme à quelle heure\u00A0?"), alt("À quelle heure ferme la pharmacie\u00A0?")),
        ),
        Ask(
            "prix", "In a store, ask how much it is.", "C'est combien\u00A0?",
            also = listOf(alt("Ça coûte combien\u00A0?"), alt("Combien ça coûte\u00A0?")),
        ),
        Ask(
            "chose", "Point at something and ask what it is.", "Qu'est-ce que c'est\u00A0?",
            also = listOf(alt("C'est quoi\u00A0?", "everyday")),
        ),
        Ask(
            "habites", "Ask a new classmate (<i>tu</i>) where they live.", "Tu habites où\u00A0?",
            also = listOf(alt("Où est-ce que tu habites\u00A0?"), alt("Où habites-tu\u00A0?", "formal")),
        ),
    )

    private fun questionWordNote(word: ExampleWord) = LessonNote(
        questionsGuid("word-${word.id}"), "french-word",
        mapOf(
            "Word" to word.word, "Meaning" to word.meaning, "IPA" to word.ipa,
            "Sentence" to word.sentence, "SentenceMeaning" to word.sentenceMeaning, "Notes" to word.note,
        ),
        cardOrder = listOf(Listen, SayIt),
    )

    private fun questionNote(sentence: Sentence) = LessonNote(
        questionsGuid("cloze-${sentence.id}"), "cloze",
        mapOf("Text" to sentence.french, "Meaning" to sentence.meaning, "Extra" to sentence.extra),
    )

    private fun askNote(ask: Ask) = LessonNote(
        questionsGuid("ask-${ask.id}"), "phrase",
        mapOf("Situation" to ask.situation, "Phrase" to ask.phrase, "Notes" to askNotes(ask)),
    )

    /** The note, then "Also correct: A or B" on a line of its own. */
    private fun askNotes(ask: Ask): String {
        val also = when (ask.also.size) {
            0 -> ""
            1 -> "Also correct: ${ask.also.single()}"
            else -> "Also correct: ${ask.also.dropLast(1).joinToString(", ")} or ${ask.also.last()}"
        }
        return listOf(ask.note, also).filter { it.isNotEmpty() }.joinToString("<br>")
    }

    private val EstCePair = LessonNote(
        questionsGuid("pair-est-ce-que"), "minimal-pair",
        mapOf(
            "WordA" to "est-ce que", "MeaningA" to "(a yes/no question)", "WordB" to "qu'est-ce que", "MeaningB" to "what …?",
            "Note" to "<i>est-ce que</i> /ɛs.kə/ starts with a vowel; <i>qu'est-ce que</i> /kɛs.kə/ with /k/.",
        ),
    )

    private val QuestionsIntro = """
        <h2>Asking questions</h2>
        <p>To ask for information you need two things: a way to make a yes/no question, and the question words.</p>
        <p>Tap ▶ to hear a question (🐢 plays it slowly), then say it aloud yourself.</p>

        <h3>Three ways to ask a yes/no question</h3>
        <ol>
        <li><b>The voice goes up</b> (everyday speech): the sentence doesn't change, only the voice rises at the end.
            ${saySentence("Vous parlez anglais\u00A0?")} The app's voice may hardly rise; listen for it when people speak.</li>
        <li><b><i>est-ce que</i> at the start</b> (correct everywhere, and the easiest): ${saySentence("Est-ce que vous parlez anglais\u00A0?")}
            Before a vowel, <i>qu'</i>: ${saySentence("Est-ce qu'il habite ici\u00A0?")}</li>
        <li><b>Inversion</b> (formal and written; learn to recognize it): the verb, a hyphen, then the subject.
            ${saySentence("Parlez-vous anglais\u00A0?")} Also in fixed phrases: ${saySentence("Comment allez-vous\u00A0?")}</li>
        </ol>
        <p>Answer with ${say("oui")} (yes) or ${say("non")} (no). After a negative question, “yes” is ${say("si")}:
        ${saySentence("Tu n'aimes pas le café\u00A0? — Si\u00A0!")} (Don't you like coffee? — Yes, I do!)</p>

        <h3>The question words</h3>
        <table class="forms">${QuestionWords.take(8).joinToString("") { row(Form(it.id, it.word, it.ipa, it.meaning, gloss = it.meaning.substringBefore(" ("))) }}</table>

        <h3>Where the question word goes</h3>
        <ul>
        <li>At the start, followed by <i>est-ce que</i>: ${saySentence("Où est-ce que tu habites\u00A0?")}
            “What” at the start is <i>qu'est-ce que</i>: ${saySentence("Qu'est-ce que tu cherches\u00A0?")}</li>
        <li>In everyday speech, often at the end, without <i>est-ce que</i>: ${saySentence("Tu habites où\u00A0?")}
            At the end, “what” is <i>quoi</i>: ${saySentence("Tu cherches quoi\u00A0?")}</li>
        <li><i>quel</i> agrees with its noun (<i>quel</i>, <i>quelle</i>, <i>quels</i>, <i>quelles</i>), and all four sound /kɛl/:
            ${saySentence("Quel est votre nom\u00A0?")} ${saySentence("Quelle heure est-il\u00A0?")}</li>
        <li><i>pourquoi</i> is answered with <i>parce que</i>: ${saySentence("Parce que j'habite à Montréal.")}</li>
        </ul>

        <h3>Being polite</h3>
        <p>Use <i>vous</i> with a stranger, in a store or at work, and in a speaking test. In Quebec people switch to <i>tu</i> quickly,
        even at work: start with <i>vous</i> and follow the other person.</p>
        <p>To get a stranger's attention, say ${say("Excusez-moi")} (excuse me), and end a request with ${say("s'il vous plaît")} (please).
        If you didn't understand: ${saySentence("Pouvez-vous répéter, s'il vous plaît\u00A0?")}</p>

        <h3>The cards</h3>
        <ul>
        <li><b>Listen</b> and <b>Say it</b> for each question word, as in the earlier lessons.</li>
        <li><b>Which one did you hear?</b> <i>est-ce que</i> or <i>qu'est-ce que</i>.</li>
        <li><b>Fill the gap:</b> the question word, or what makes the question, in a short question.</li>
        <li><b>What do you say?</b> At the end, a situation in English: you ask the question in French, aloud.
            The back shows the other correct ways to ask it too.</li>
        </ul>
    """.trimIndent()

    val PoserDesQuestions = Lesson(
        key = QuestionsKey,
        // 1 (2026-12-08): before the owner's reviewer.
        // 2 (2026-12-08, after the reviewer): the other correct answers on the back of "What do you say?"; tu in Quebec.
        version = 2,
        deckName = "Français::Grammaire::03 Poser des questions",
        language = DeckLanguage.French,
        intro = QuestionsIntro,
        // The question words with the pair after the second of its two, the gap sentences, then the questions to say.
        notes = QuestionWords.flatMap { word ->
            listOf(questionWordNote(word)) + if (word.id == "qu-est-ce-que") listOf(EstCePair) else emptyList()
        } + QuestionSentences.map(::questionNote) + Asks.map(::askNote),
    )

    // ---------------------------------------------------------------- Grammaire 04: aller, faire, venir, prendre, and the near future

    private const val FourVerbsKey = "fr-g04"
    private fun fourVerbsGuid(part: String) = "remember:$FourVerbsKey:$part"

    // Six forms of each verb get cards; elle and on sound like il, and elles like ils (the introduction says so).
    private val Aller = listOf(
        Form("aller-je", "je vais", "ʒə vɛ", "I go, I'm going"),
        Form("aller-tu", "tu vas", "ty va", "you go (to one person you know well)", gloss = "you go (informal)"),
        Form("aller-il", "il va", "il va", "he goes"),
        Form("aller-nous", "nous allons", "nu.z‿a.lɔ̃", "we go (with <i>nous</i>)", "Liaison: nous‿allons, with /z/.", gloss = "we go"),
        Form("aller-vous", "vous allez", "vu.z‿a.le", "you go (polite, or to several people)", "Liaison: vous‿allez, with /z/.", gloss = "you go (polite or plural)"),
        Form("aller-ils", "ils vont", "il vɔ̃", "they go", "/v/. Don't confuse it with <i>ils font</i> /il fɔ̃/, they do."),
    )

    private val Faire = listOf(
        Form("faire-je", "je fais", "ʒə fɛ", "I do, I make"),
        Form("faire-tu", "tu fais", "ty fɛ", "you do, you make (to one person you know well)", gloss = "you do (informal)"),
        Form("faire-il", "il fait", "il fɛ", "he does, he makes", "The t is silent. <i>Il fait froid.</i> = It's cold (the weather)."),
        Form(
            "faire-nous", "nous faisons", "nu fə.zɔ̃", "we do, we make (with <i>nous</i>)",
            "Here <b>ai</b> sounds /ə/: /fə.zɔ̃/.", gloss = "we do",
        ),
        Form(
            "faire-vous", "vous faites", "vu fɛt", "you do, you make (polite, or to several people)",
            "Not <i>faisez</i>: like <i>vous êtes</i>, it ends in -tes.", gloss = "you do (polite or plural)",
        ),
        Form("faire-ils", "ils font", "il fɔ̃", "they do, they make", "/f/. Don't confuse it with <i>ils vont</i> /il vɔ̃/, they go.", gloss = "they do"),
    )

    private val Venir = listOf(
        Form("venir-je", "je viens", "ʒə vjɛ̃", "I come, I'm coming"),
        Form("venir-tu", "tu viens", "ty vjɛ̃", "you come (to one person you know well)", gloss = "you come (informal)"),
        Form("venir-il", "il vient", "il vjɛ̃", "he comes", "The t is silent; the word ends in a nasal vowel, /vjɛ̃/."),
        Form("venir-nous", "nous venons", "nu və.nɔ̃", "we come (with <i>nous</i>)", gloss = "we come"),
        Form("venir-vous", "vous venez", "vu və.ne", "you come (polite, or to several people)", gloss = "you come (polite or plural)"),
        Form(
            "venir-ils", "ils viennent", "il vjɛn", "they come",
            "Two n's, and the n is heard: /vjɛn/. The singular <i>il vient</i> /vjɛ̃/ has no /n/.",
        ),
    )

    private val Prendre = listOf(
        Form("prendre-je", "je prends", "ʒə pʁɑ̃", "I take", "With food and drinks, “I'll have”: <i>Je prends un café.</i>"),
        Form("prendre-tu", "tu prends", "ty pʁɑ̃", "you take (to one person you know well)", gloss = "you take (informal)"),
        Form("prendre-il", "il prend", "il pʁɑ̃", "he takes", "The d is silent."),
        Form("prendre-nous", "nous prenons", "nu pʁə.nɔ̃", "we take (with <i>nous</i>)", "One n, and /ə/: /pʁə.nɔ̃/.", gloss = "we take"),
        Form("prendre-vous", "vous prenez", "vu pʁə.ne", "you take (polite, or to several people)", gloss = "you take (polite or plural)"),
        Form(
            "prendre-ils", "ils prennent", "il pʁɛn", "they take",
            "Two n's, and /ɛ/: /pʁɛn/. The singular <i>il prend</i> /pʁɑ̃/ has no /n/.",
        ),
    )

    private const val FuturProche = "The near future: <i>aller</i> + a verb in the infinitive, like “I'm going to …”."
    private val FourVerbSentences = listOf(
        // aller
        Sentence("aller-au", "Je {{c1::vais}} au travail en autobus.", "I go to work by bus.", "<i>à</i> + <i>le</i> = <b>au</b>: <i>au travail</i>, <i>au Québec</i>."),
        Sentence(
            "aller-epicerie", "Tu {{c1::vas}} à l'épicerie\u00A0?", "Are you going to the grocery store?",
            "<i>l'épicerie</i> = the grocery store.",
        ),
        Sentence(
            "aller-quebec", "Nous {{c1::allons}} à Québec en fin de semaine.", "We're going to Quebec City on the weekend.",
            "<i>à Québec</i> = to Quebec City; <i>au Québec</i> = to the province. <i>en fin de semaine</i> = on the weekend (Quebec).",
        ),
        // faire
        Sentence(
            "faire-froid", "Il {{c1::fait}} froid aujourd'hui.", "It's cold today.",
            "The weather with <i>faire</i>: <i>il fait froid</i>, <i>il fait chaud</i>, <i>il fait beau</i>.",
        ),
        Sentence(
            "faire-vie", "Qu'est-ce que vous {{c1::faites}} dans la vie\u00A0?", "What do you do for a living?",
            "A common question when you meet someone.",
        ),
        Sentence(
            "faire-epicerie", "Le samedi, on {{c1::fait}} l'épicerie.", "On Saturdays, we do the grocery shopping.",
            "<i>faire l'épicerie</i> is said in Quebec; in France, <i>faire les courses</i>.",
        ),
        Sentence(
            "faire-ski", "Ils {{c1::font}} du ski à Mont-Tremblant.", "They go skiing at Mont-Tremblant.",
            "<i>faire du</i> + a sport: <i>faire du ski</i>, <i>faire du vélo</i>.",
        ),
        // venir
        Sentence(
            "venir-du", "Je {{c1::viens}} du Mexique.", "I'm from Mexico.",
            "<i>venir de</i> = to come from. <i>de</i> + <i>le</i> = <b>du</b> (le Mexique); before most feminine countries just <i>de</i>: " +
                "<i>Je viens de France.</i> Before a vowel, <b>d'</b>: <i>Je viens d'Italie.</i> <i>Je viens d'Iran.</i>",
        ),
        Sentence("venir-avec", "Vous {{c1::venez}} avec nous\u00A0?", "Are you coming with us?"),
        Sentence(
            "venir-chez", "Ils {{c1::viennent}} chez nous ce soir.", "They're coming to our place tonight.",
            "<i>chez nous</i> = at or to our place.",
        ),
        // prendre
        Sentence("prendre-metro", "Je {{c1::prends}} le métro tous les jours.", "I take the metro every day."),
        Sentence(
            "prendre-cafe", "Qu'est-ce que tu {{c1::prends}}\u00A0? — Un café, s'il te plaît.", "What are you having? — A coffee, please.",
            "With food and drinks, <i>prendre</i> = to have. <i>s'il te plaît</i> with <i>tu</i>, <i>s'il vous plaît</i> with <i>vous</i>.",
        ),
        Sentence("prendre-autobus", "Nous {{c1::prenons}} l'autobus à huit heures.", "We take the bus at eight o'clock."),
        // the near future
        Sentence("futur-je", "Je {{c1::vais}} étudier ce soir.", "I'm going to study tonight.", FuturProche),
        Sentence("futur-on", "On {{c1::va}} regarder un film ce soir.", "We're going to watch a movie tonight."),
        Sentence("futur-neiger", "Il {{c1::va}} neiger demain.", "It's going to snow tomorrow.", "<i>neiger</i> = to snow; <i>il neige</i> = it's snowing."),
        Sentence(
            "futur-negation", "Je {{c1::ne vais pas}} travailler samedi.", "I'm not going to work on Saturday.",
            "<i>ne … pas</i> goes around <i>aller</i>, not around the second verb.",
        ),
        Sentence("futur-avion", "Vous {{c1::allez}} prendre l'avion\u00A0?", "Are you going to take the plane?"),
    )

    private fun fourVerbsFormNote(form: Form) = LessonNote(
        fourVerbsGuid("form-${form.id}"), "french-word",
        keepEndings(mapOf("Word" to form.french, "Meaning" to form.meaning, "IPA" to form.ipa, "Notes" to form.note)),
        cardOrder = listOf(Listen, SayIt),
    )

    private fun fourVerbsSentenceNote(sentence: Sentence) = LessonNote(
        fourVerbsGuid("cloze-${sentence.id}"), "cloze",
        keepEndings(mapOf("Text" to sentence.french, "Meaning" to sentence.meaning, "Extra" to sentence.extra)),
    )

    private fun fourVerbsPair(id: String, a: Form, b: Form, note: String) = LessonNote(
        fourVerbsGuid("pair-$id"), "minimal-pair",
        mapOf("WordA" to a.french, "MeaningA" to a.gloss, "WordB" to b.french, "MeaningB" to b.gloss, "Note" to note),
    )

    private val VontFont = fourVerbsPair(
        "vont-font", Aller.last(), Faire.last(),
        "<i>vont</i> starts with /v/, <i>font</i> with /f/. Both are said with the upper teeth on the lower lip; /v/ buzzes, /f/ doesn't.",
    )
    private val VientViennent = fourVerbsPair(
        "vient-viennent", Venir[2], Venir.last(),
        "No liaison tells them apart: only the verb does. <i>il vient</i> /vjɛ̃/ ends in a nasal vowel; <i>ils viennent</i> /vjɛn/ in /n/.",
    )
    private val PrendPrennent = fourVerbsPair(
        "prend-prennent", Prendre[2], Prendre.last(),
        "<i>il prend</i> /pʁɑ̃/ ends in a nasal vowel; <i>ils prennent</i> /pʁɛn/ in /n/.",
    )

    private fun verbTable(forms: List<Form>) = "<table class=\"forms\">${forms.joinToString("") { row(it) }}</table>"

    private val FourVerbsIntro = """
        <h2>aller, faire, venir, prendre, and the near future</h2>
        <p>Four of the most used verbs in French. All four are irregular, so each form is learned by heart, as with <i>être</i> and <i>avoir</i>.
        <i>elle</i> and <i>on</i> take the same form as <i>il</i>, and <i>elles</i> the same as <i>ils</i>.</p>
        <p>Tap ▶ to hear a form (🐢 plays it slowly), then say it aloud yourself.</p>

        <h3>aller: to go</h3>
        ${verbTable(Aller)}
        <h3>faire: to do, to make</h3>
        ${verbTable(Faire)}
        <h3>venir: to come</h3>
        ${verbTable(Venir)}
        <h3>prendre: to take</h3>
        ${verbTable(Prendre)}

        <h3>Things to notice</h3>
        <ol>
        <li><b><i>aller à</i>:</b> <i>à</i> + <i>le</i> becomes <i>au</i>, <i>à</i> + <i>les</i> becomes <i>aux</i>.
            ${saySentence("Je vais au travail.")} ${saySentence("Elle va à la pharmacie.")} ${saySentence("Tu vas à l'épicerie\u00A0?")}</li>
        <li><b><i>faire</i></b> is used for many activities and for the weather: ${saySentence("Ils font du ski.")}
            ${saySentence("Il fait froid.")} (It's cold.) <i>nous faisons</i> is said /fə.zɔ̃/, and <i>vous faites</i> ends like <i>vous êtes</i>.</li>
        <li><b><i>venir de</i></b> says where someone comes from: ${saySentence("Je viens du Mexique.")} ${saySentence("Elle vient de France.")}</li>
        <li><b><i>prendre</i></b> is used for transport, and for food and drinks: ${saySentence("Je prends le métro.")}
            ${saySentence("Je prends un café.")} (I'll have a coffee.)</li>
        <li><b>Listen for the plural.</b> <i>venir</i> and <i>prendre</i> add /n/ in the plural: ${say("il vient")} ${say("ils viennent")}
            ${say("il prend")} ${say("ils prennent")} And <i>ils vont</i> (they go) and <i>ils font</i> (they do) differ only in /v/ and /f/:
            ${say("ils vont")} ${say("ils font")}</li>
        </ol>

        <h3>The near future: <i>aller</i> + a verb</h3>
        <p>To say what you are going to do, use <i>aller</i> in the present and then the verb in the infinitive (the form in the dictionary,
        such as <i>étudier</i>), just like “I'm going to …” in English:</p>
        <p>${saySentence("Je vais étudier ce soir.")} (I'm going to study tonight.) ${saySentence("Il va neiger demain.")} (It's going to snow tomorrow.)</p>
        <p><i>ne … pas</i> goes around <i>aller</i>: ${saySentence("Je ne vais pas travailler samedi.")} (I'm not going to work on Saturday.)</p>
        <p>Time words that go with it: ${say("demain")} (tomorrow), ${say("ce soir")} (tonight), ${say("la semaine prochaine")} (next week),
        ${say("en fin de semaine")} (on the weekend, in Quebec).</p>

        <h3>The cards</h3>
        <ul>
        <li><b>Listen</b> and <b>Say it</b> for six forms of each verb, as in lesson 01.</li>
        <li><b>Which one did you hear?</b> <i>ils vont</i> or <i>ils font</i>, <i>il vient</i> or <i>ils viennent</i>, <i>il prend</i> or <i>ils prennent</i>.</li>
        <li><b>Fill the gap:</b> the verb in a short sentence, then in the near future.</li>
        </ul>
    """.trimIndent()

    val AllerFaireVenirPrendre = Lesson(
        key = FourVerbsKey,
        // 1 (2026-12-08): before the owner's reviewer.
        // 2 (2026-12-08, after the reviewer): d' before a vowel on the venir de card.
        version = 2,
        deckName = "Français::Grammaire::04 aller, faire, venir, prendre",
        language = DeckLanguage.French,
        intro = keepEndings(FourVerbsIntro),
        // The four verbs in turn, each pair after the second of its two forms; then the sentences, the near future last.
        notes = Aller.map(::fourVerbsFormNote) +
            Faire.map(::fourVerbsFormNote) + VontFont +
            Venir.map(::fourVerbsFormNote) + VientViennent +
            Prendre.map(::fourVerbsFormNote) + PrendPrennent +
            FourVerbSentences.map(::fourVerbsSentenceNote),
    )

    val All: List<Lesson> =
        listOf(EtreAvoirPresent, MaisonVieQuotidienne, VerbesEnEr, NombresHeuresJoursPrix, PoserDesQuestions, AllerFaireVenirPrendre)
}
