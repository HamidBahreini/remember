package io.github.hamidbahreini.remember.review

import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes
import io.github.hamidbahreini.remember.review.template.CardColors
import io.github.hamidbahreini.remember.review.template.CardFaces
import io.github.hamidbahreini.remember.review.template.CardPage
import io.github.hamidbahreini.remember.review.template.PlayItem
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardPageTest {
    private val colors = CardColors(
        text = 0x161D1C, line = 0xBEC9C6, accent = 0x006A63, button = 0xCCE8E4, onButton = 0x051F1D,
        genderMasculine = 0x1565C0, genderFeminine = 0x0000FF,
    )

    @Test
    fun `the page carries the card, the note type css and the colours`() {
        val page = CardPage.build("<b>pomme</b>", ".word { color: red; }", colors, templateOrd = 1)
        assertTrue(page.startsWith("<!DOCTYPE html>"))
        assertTrue(page.contains("<div class=\"card card2\"><b>pomme</b></div>"))
        assertTrue(page.contains("<style>.word { color: red; }</style>"))
        assertTrue(page.contains("--text: #161D1C;"))
        assertTrue(page.contains("--gender-m: #1565C0;"))
        assertTrue(page.contains("--gender-f: #0000FF;")) // leading zeros are kept
    }

    @Test
    fun `the page allows local pictures and nothing else`() {
        val page = CardPage.build("", "", colors)
        assertTrue(page.contains("Content-Security-Policy\" content=\"default-src 'none'; img-src 'self'; style-src 'unsafe-inline'\""))
        assertFalse(page.contains("<script"))
    }

    @Test
    fun `css cannot break out of its style block`() {
        val page = CardPage.build("", "a{}</style><script>alert(1)</script><style>", colors)
        assertFalse(page.contains("<script"))
        assertEquals(2, Regex("</style>").findAll(page).count()) // only the page's own two blocks are closed
    }

    @Test
    fun `colours are written with Latin digits in a Persian locale`() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("fa-IR"))
        try {
            assertTrue(CardPage.build("", "", colors).contains("--line: #BEC9C6;"))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `both sides of a standard card are rendered from its template`() {
        val frenchWord = BuiltInNoteTypes.All.first { it.builtInKey == "french-word" }
        val fields = mapOf("Word" to "la pomme", "Gender" to "f", "MeaningFa" to "سیب", "Picture" to "pomme.webp")

        val pictureCard = CardFaces.render(frenchWord, fields, ord = 0)!!
        assertTrue(pictureCard.front.html.contains("src=\"/media/pomme.webp\""))
        assertFalse(pictureCard.front.html.contains("la pomme"))
        assertTrue(pictureCard.back.html.contains("<div class=\"word gender-f\">"))
        assertTrue(pictureCard.back.html.startsWith(pictureCard.front.html)) // {{FrontSide}}

        val listeningCard = CardFaces.render(frenchWord, fields, ord = 1)!!
        assertEquals(listOf(PlayItem.Tts("fr_FR", "la pomme")), listeningCard.front.playItems)

        assertNull(CardFaces.render(frenchWord, fields, ord = 9))
    }

    @Test
    fun `a cloze card hides the gap with its own number`() {
        val cloze = BuiltInNoteTypes.All.first { it.builtInKey == "cloze" }
        val fields = mapOf("Text" to "Je {{c1::suis}} allé {{c2::au::à + le}} marché.")

        val second = CardFaces.render(cloze, fields, ord = 1)!!
        assertTrue(second.front.html.contains("Je suis allé <span class=\"cloze\">[à + le]</span> marché."))
        assertTrue(second.back.html.contains("Je suis allé <span class=\"cloze\">au</span> marché."))
    }
}
