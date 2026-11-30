package io.github.hamidbahreini.remember.review

import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.review.template.PlayLinks
import io.github.hamidbahreini.remember.review.template.PlayTap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayLinksTest {
    @Test
    fun `a link leads back to the same item`() {
        val items = listOf(
            PlayItem.File("pomme.mp3"),
            PlayItem.File("phrase 1 + 2 (été).mp3"),
            PlayItem.Tts("fr_FR", "la pomme"),
            PlayItem.Tts("fr_FR", "Qu'est-ce que c'est ? 50% / 2 + 1 & «été»"),
            PlayItem.Tts("fa_IR", "سیب"),
        )
        for (item in items) {
            assertEquals(PlayTap(item), PlayLinks.parse(PlayLinks.link(item)))
            assertEquals(PlayTap(item, slow = true), PlayLinks.parse(PlayLinks.link(item, slow = true)))
        }
    }

    @Test
    fun `links have a fixed form`() {
        assertEquals("remember://play/phrase%201.mp3", PlayLinks.link(PlayItem.File("phrase 1.mp3")))
        assertEquals("remember://tts/fr_FR/la%20pomme", PlayLinks.link(PlayItem.Tts("fr_FR", "la pomme")))
        assertEquals("remember://slow/tts/fr_FR/la%20pomme", PlayLinks.link(PlayItem.Tts("fr_FR", "la pomme"), slow = true))
    }

    @Test
    fun `every play button comes with a slow one next to it`() {
        assertEquals(
            "<span class=\"plays\"><a class=\"play tts\" href=\"remember://tts/fr_FR/oui\">▶</a>" +
                "<a class=\"play tts slow\" href=\"remember://slow/tts/fr_FR/oui\">🐢</a></span>",
            PlayLinks.buttons(PlayItem.Tts("fr_FR", "oui"), "play tts"),
        )
    }

    @Test
    fun `anything that is not a play link is refused`() {
        val refused = listOf(
            "https://example.com/pomme.mp3",
            "remember://play/",
            "remember://play/a/b.mp3",
            "remember://play/..",
            "remember://play/..%2Fsecret.mp3", // a path, not a file name
            "remember://play/%zz.mp3", // a broken escape
            "remember://tts/fr_FR",
            "remember://tts/fr_FR/",
            "remember://tts//bonjour",
            "remember://open/settings",
            "remember://slow/",
            "remember://slow",
            "remember://slow/slow/tts/fr_FR/oui",
            "remember://",
            "",
        )
        for (url in refused) assertNull(url, PlayLinks.parse(url))
    }
}
