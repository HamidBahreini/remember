package com.yaad.app.review

import com.yaad.app.review.template.PlayItem
import com.yaad.app.review.template.PlayLinks
import com.yaad.app.review.template.PlayTap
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
        assertEquals("yaad://play/phrase%201.mp3", PlayLinks.link(PlayItem.File("phrase 1.mp3")))
        assertEquals("yaad://tts/fr_FR/la%20pomme", PlayLinks.link(PlayItem.Tts("fr_FR", "la pomme")))
        assertEquals("yaad://slow/tts/fr_FR/la%20pomme", PlayLinks.link(PlayItem.Tts("fr_FR", "la pomme"), slow = true))
    }

    @Test
    fun `every play button comes with a slow one next to it`() {
        assertEquals(
            "<span class=\"plays\"><a class=\"play tts\" href=\"yaad://tts/fr_FR/oui\">▶</a>" +
                "<a class=\"play tts slow\" href=\"yaad://slow/tts/fr_FR/oui\">🐢</a></span>",
            PlayLinks.buttons(PlayItem.Tts("fr_FR", "oui"), "play tts"),
        )
    }

    @Test
    fun `anything that is not a play link is refused`() {
        val refused = listOf(
            "https://example.com/pomme.mp3",
            "yaad://play/",
            "yaad://play/a/b.mp3",
            "yaad://play/..",
            "yaad://play/..%2Fsecret.mp3", // a path, not a file name
            "yaad://play/%zz.mp3", // a broken escape
            "yaad://tts/fr_FR",
            "yaad://tts/fr_FR/",
            "yaad://tts//bonjour",
            "yaad://open/settings",
            "yaad://slow/",
            "yaad://slow",
            "yaad://slow/slow/tts/fr_FR/oui",
            "yaad://",
            "",
        )
        for (url in refused) assertNull(url, PlayLinks.parse(url))
    }
}
