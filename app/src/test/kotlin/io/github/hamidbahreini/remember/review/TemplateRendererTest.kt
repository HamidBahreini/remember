package io.github.hamidbahreini.remember.review

import io.github.hamidbahreini.remember.review.template.TemplateProblem
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.review.template.CardSide
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.review.template.PlayLinks
import io.github.hamidbahreini.remember.review.template.TemplateRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateRendererTest {
    private val renderer = TemplateRenderer(
        listOf(
            FieldDef("Word"), FieldDef("Gender"), FieldDef("MeaningFa", FieldDirection.Rtl), FieldDef("Notes", FieldDirection.Auto),
            FieldDef("Picture", kind = FieldKind.Image), FieldDef("MyPhoto", kind = FieldKind.Image), FieldDef("Audio", kind = FieldKind.Audio), FieldDef("Text"),
        ),
    )
    private val fields = mapOf(
        "Word" to "la <b>pomme</b>", "Gender" to "f", "MeaningFa" to "سیب", "Notes" to "",
        "Picture" to "pomme.webp", "MyPhoto" to "", "Audio" to "pomme.mp3", "Text" to "",
    )

    private fun front(template: String, values: Map<String, String> = fields, cloze: Int? = null) = renderer.render(template, values, CardSide.Front, cloze)
    private fun html(template: String, values: Map<String, String> = fields) = front(template, values).html

    @Test
    fun `a text field is shown in its own writing direction`() {
        assertEquals("<span class=\"field field-Word\" dir=\"ltr\">la <b>pomme</b></span>", html("{{Word}}"))
        assertEquals("<p><span class=\"field field-MeaningFa\" dir=\"rtl\">سیب</span></p>", html("<p>{{ MeaningFa }}</p>"))
        assertEquals("<span class=\"field field-Notes\" dir=\"auto\">x</span>", html("{{Notes}}", fields + ("Notes" to "x")))
        assertEquals("", html("{{Notes}}")) // an empty field leaves nothing behind
    }

    @Test
    fun `field content is cleaned before it is shown`() {
        val dirty = fields + ("Word" to "pomme<script>alert(1)</script><img src=\"https://example.com/x.png\">")
        assertEquals("<span class=\"field field-Word\" dir=\"ltr\">pomme</span>", html("{{Word}}", dirty))
    }

    @Test
    fun `an image field becomes a picture and an audio field a play button`() {
        assertEquals("<img class=\"field field-Picture\" src=\"/media/pomme.webp\" alt=\"\">", html("{{Picture}}"))
        assertEquals("", html("{{MyPhoto}}"))
        val audio = front("{{Audio}}")
        assertEquals(PlayLinks.buttons(PlayItem.File("pomme.mp3"), "play"), audio.html)
        assertEquals(listOf(PlayItem.File("pomme.mp3")), audio.playItems)
        assertEquals("", html("{{Picture}}", fields + ("Picture" to "https://example.com/a.png")))
    }

    @Test
    fun `inside a tag a field gives plain text only`() {
        assertEquals("<div class=\"word gender-f\">x</div>", html("<div class=\"word gender-{{Gender}}\">x</div>"))
        assertEquals("<img src=\"/media/pomme.webp\">", html("<img src=\"{{Picture}}\">"))
        val attack = fields + ("Gender" to "f\" onclick=\"steal()")
        assertEquals("<div class=\"gender-f&quot; onclick=&quot;steal()\">x</div>", html("<div class=\"gender-{{Gender}}\">x</div>", attack))
    }

    @Test
    fun `sections depend on whether a field has content`() {
        val template = "{{#MyPhoto}}mine{{/MyPhoto}}{{^MyPhoto}}{{#Picture}}stock{{/Picture}}{{^Picture}}none{{/Picture}}{{/MyPhoto}}"
        assertEquals("stock", html(template))
        assertEquals("mine", html(template, fields + ("MyPhoto" to "me.jpg")))
        assertEquals("none", html(template, fields + ("Picture" to "")))
        assertEquals("", html("{{#Notes}}<hr>{{Notes}}{{/Notes}}", fields + ("Notes" to " <br> ")))
    }

    @Test
    fun `the back can repeat the front`() {
        val frontSide = front("{{Word}}")
        val back = renderer.render("{{FrontSide}}<hr>{{MeaningFa}}", fields, CardSide.Back, frontSide = frontSide)
        assertEquals(frontSide.html + "<hr><span class=\"field field-MeaningFa\" dir=\"rtl\">سیب</span>", back.html)
    }

    @Test
    fun `a cloze hides its own answer on the front and shows it on the back`() {
        val values = fields + ("Text" to "Je {{c1::mange}} une {{c2::pomme::fruit}}.")
        val open = "<span class=\"cloze\">"
        assertEquals("Je $open[...]</span> une pomme.", front("{{cloze:Text}}", values, cloze = 1).html)
        assertEquals("Je mange une $open[fruit]</span>.", front("{{cloze:Text}}", values, cloze = 2).html)
        assertEquals("Je ${open}mange</span> une pomme.", renderer.render("{{cloze:Text}}", values, CardSide.Back, clozeNumber = 1).html)
        assertEquals(listOf(1, 2), TemplateRenderer.clozeNumbers(values.getValue("Text")))
        assertEquals(listOf(1, 3), TemplateRenderer.clozeNumbers("{{c3::a}} {{c1::b}} {{c3::c}}"))
        assertEquals(listOf("Text"), TemplateRenderer.clozeFields("{{cloze:Text}}<br>{{Notes}}"))
    }

    @Test
    fun `tts makes a button that reads the field as plain text`() {
        val result = front("{{tts fr_FR:Word}}")
        assertEquals(PlayLinks.buttons(PlayItem.Tts("fr_FR", "la pomme"), "play tts"), result.html)
        assertEquals(listOf(PlayItem.Tts("fr_FR", "la pomme")), result.playItems)
        assertEquals("", html("{{tts fr_FR:Notes}}"))
    }

    @Test
    fun `sound tags in a field become play buttons, in order`() {
        val result = front("{{Audio}}{{Notes}}", fields + ("Notes" to "écoute [sound:phrase 1.mp3]"))
        assertEquals(listOf(PlayItem.File("pomme.mp3"), PlayItem.File("phrase 1.mp3")), result.playItems)
        assertTrue(result.html.contains("href=\"remember://play/phrase%201.mp3\""))
        assertEquals("", html("{{Notes}}", fields + ("Notes" to "[sound:../../etc/passwd]")).substringAfter("dir=\"auto\">").substringBefore("</span>"))
    }

    @Test
    fun `mistakes in a template are reported and do not break the card`() {
        val unknown = front("a {{Nope}} b")
        assertEquals("a <span class=\"template-error\">{unknown field: Nope}</span> b", unknown.html)
        assertEquals(listOf(TemplateProblem.UnknownField("{{Nope}}")), unknown.problems)
        assertEquals(listOf(TemplateProblem.SectionNotClosed("{{#Word}}", "{{/Word}}")), front("{{#Word}}x").problems)
        assertEquals(listOf(TemplateProblem.NothingToClose("{{/Word}}")), front("x{{/Word}}").problems)
        assertTrue(front("{{Word}}{{#Notes}}n{{/Notes}}").problems.isEmpty())
    }

    @Test
    fun `text and type placeholders`() {
        assertEquals("la pomme", html("{{text:Word}}"))
        assertEquals("", html("{{type:Word}}"))
    }

    @Test
    fun `tts without a language reads in the language of the deck`() {
        val french = TemplateRenderer(listOf(FieldDef("Word")), defaultTtsLocale = "fr_FR")
        assertEquals(listOf(PlayItem.Tts("fr_FR", "la pomme")), french.render("{{tts:Word}}", mapOf("Word" to "la pomme"), CardSide.Back).playItems)
        // A language written in the template wins; without a deck language the phone's default voice reads.
        assertEquals(listOf(PlayItem.Tts("en_US", "apple")), french.render("{{tts en_US:Word}}", mapOf("Word" to "apple"), CardSide.Back).playItems)
        assertEquals(listOf(PlayItem.Tts("und", "x")), TemplateRenderer(listOf(FieldDef("Word"))).render("{{tts:Word}}", mapOf("Word" to "x"), CardSide.Back).playItems)
    }

    @Test
    fun `a cloze sentence is read aloud in full, without its marks`() {
        val cloze = TemplateRenderer(listOf(FieldDef("Text")), defaultTtsLocale = "fr_FR")
        val result = cloze.render("{{cloze:Text}}{{tts:Text}}", mapOf("Text" to "J'{{c1::ai}} trente ans, {{c2::et toi::and you}}\u00A0?"), CardSide.Back, clozeNumber = 1)
        assertEquals(listOf(PlayItem.Tts("fr_FR", "J'ai trente ans, et toi ?")), result.playItems)
    }
}
