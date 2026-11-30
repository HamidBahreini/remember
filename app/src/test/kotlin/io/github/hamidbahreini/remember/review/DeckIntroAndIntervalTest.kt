package io.github.hamidbahreini.remember.review

import io.github.hamidbahreini.remember.review.template.DeckIntro
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.review.template.PlayLinks
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckIntroAndIntervalTest {
    @Test
    fun `an introduction keeps its formatting and turns marks into play buttons`() {
        val intro = DeckIntro.render(
            "<h2>Title</h2><table class=\"forms\"><tr><td>je suis</td><td>[tts fr_FR:je suis]</td></tr></table>" +
                "<p>Listen: [sound:intro 1.mp3] and [tts en_US:hello there]</p>",
        )
        assertTrue(intro.html.startsWith("<h2>Title</h2><table class=\"forms\"><tr><td>je suis</td><td>" + PlayLinks.buttons(PlayItem.Tts("fr_FR", "je suis"), "play tts")))
        assertEquals(listOf(PlayItem.Tts("fr_FR", "je suis"), PlayItem.Tts("en_US", "hello there"), PlayItem.File("intro 1.mp3")), intro.playItems.sortedBy { it is PlayItem.File })
    }

    @Test
    fun `an introduction is cleaned like a note field`() {
        val intro = DeckIntro.render("<script>alert(1)</script><a href=\"https://example.com\">link</a><img src=\"https://example.com/a.png\">ok [sound:../x.mp3] [tts :nothing]")
        assertFalse(intro.html.contains("<script") || intro.html.contains("href=\"https") || intro.html.contains("<img"))
        assertEquals(emptyList<PlayItem>(), intro.playItems)
    }

    @Test
    fun `a waiting time is shown in the unit a person would use`() {
        fun interval(duration: Duration) = Interval.of(duration).let { "${it.amount} ${it.unit}" }
        assertEquals("1.0 Minutes", interval(Duration.ofSeconds(20)))
        assertEquals("1.0 Minutes", interval(Duration.ofMinutes(1)))
        assertEquals("10.0 Minutes", interval(Duration.ofMinutes(10)))
        assertEquals("2.0 Hours", interval(Duration.ofMinutes(110)))
        assertEquals("1.0 Days", interval(Duration.ofHours(24)))
        assertEquals("4.0 Days", interval(Duration.ofHours(93)))
        assertEquals("1.5 Months", interval(Duration.ofDays(46)))
        assertEquals("2.1 Years", interval(Duration.ofDays(767)))
        assertTrue(Interval.of(Duration.ofDays(4)).isWhole)
        assertFalse(Interval.of(Duration.ofDays(46)).isWhole)
    }
}
