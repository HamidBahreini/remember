package io.github.hamidbahreini.remember.review.template

import java.net.URLDecoder
import java.net.URLEncoder

/** A tapped play button: what to play, and whether slowly (the 🐢 button next to every ▶). */
data class PlayTap(val item: PlayItem, val slow: Boolean = false)

/**
 * The links behind the play buttons of a card: `remember://play/<file>` and `remember://tts/<locale>/<text>`.
 * The 🐢 button has the same link with `slow/` in front: `remember://slow/tts/<locale>/<text>`.
 *
 * The card view never follows these links. It turns a tapped link back into a [PlayTap] with [parse]
 * and plays it itself, which is why cards need no JavaScript.
 */
object PlayLinks {
    private const val Scheme = "remember://"
    private const val Slow = "slow"

    fun link(item: PlayItem, slow: Boolean = false): String {
        val path = when (item) {
            is PlayItem.File -> "play/${encode(item.fileName)}"
            is PlayItem.Tts -> "tts/${encode(item.locale)}/${encode(item.text)}"
        }
        return Scheme + (if (slow) "$Slow/" else "") + path
    }

    /**
     * Both play buttons of [item] side by side: ▶ at the normal speed and 🐢 slowly.
     * They are kept on one line together.
     */
    fun buttons(item: PlayItem, cssClasses: String): String =
        "<span class=\"plays\"><a class=\"$cssClasses\" href=\"${link(item)}\">▶</a>" +
            "<a class=\"$cssClasses slow\" href=\"${link(item, slow = true)}\">🐢</a></span>"

    /** The tap a link stands for, or null if [url] is not a valid play link. */
    fun parse(url: String): PlayTap? {
        if (!url.startsWith(Scheme, ignoreCase = true)) return null
        var parts = url.substring(Scheme.length).split('/')
        val slow = parts[0].equals(Slow, ignoreCase = true)
        if (slow) parts = parts.drop(1)
        if (parts.isEmpty()) return null
        val values = try {
            parts.drop(1).map { URLDecoder.decode(it.replace("+", "%2B"), Charsets.UTF_8) }
        } catch (_: IllegalArgumentException) {
            return null // a broken %-escape
        }
        val item = when {
            parts[0].equals("play", ignoreCase = true) && values.size == 1 ->
                values[0].takeIf { HtmlSanitizer.mediaUrl(it) != null }?.let(PlayItem::File)
            parts[0].equals("tts", ignoreCase = true) && values.size == 2 && values.all { it.isNotBlank() } ->
                PlayItem.Tts(values[0], values[1])
            else -> null
        }
        return item?.let { PlayTap(it, slow) }
    }

    private fun encode(text: String) = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")
}
