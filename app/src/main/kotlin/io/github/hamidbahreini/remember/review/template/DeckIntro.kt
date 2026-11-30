package io.github.hamidbahreini.remember.review.template

/**
 * The introduction of a deck: its description, shown like a card before I start studying (SPEC §5.3).
 * A lesson deck explains its topic here, with play buttons.
 *
 * The description is HTML, cleaned like a note field, plus two marks:
 * - `[tts fr_FR:nous avons]` becomes a button that reads the text aloud in that language;
 * - `[sound:file.mp3]` becomes a button that plays a media file.
 */
object DeckIntro {
    private val TtsMark = Regex("""\[tts ([A-Za-z]{2,3}(?:_[A-Za-z]{2})?):([^\]]+)\]""")
    private val SoundMark = Regex("""\[sound:([^\]]+)\]""")

    fun render(description: String): RenderedSide {
        val playItems = ArrayList<PlayItem>()
        fun button(item: PlayItem, cssClasses: String): String {
            playItems += item
            return PlayLinks.buttons(item, cssClasses)
        }
        var html = HtmlSanitizer.sanitize(description)
        html = TtsMark.replace(html) { match ->
            val text = HtmlSanitizer.plainText(match.groupValues[2])
            if (text.isEmpty()) "" else button(PlayItem.Tts(match.groupValues[1], text), "play tts")
        }
        html = SoundMark.replace(html) { match ->
            val file = match.groupValues[1].trim()
            if (HtmlSanitizer.mediaUrl(file) == null) "" else button(PlayItem.File(file), "play")
        }
        return RenderedSide(html, playItems, problems = emptyList())
    }

    /** The look of a deck introduction. Colours come from the same CSS variables as on cards. */
    val Css = """
        .card { font-family: sans-serif; font-size: 17px; line-height: 1.5; color: var(--text, #161D1C); }
        h2 { font-size: 1.35em; margin: 0 0 8px; }
        h3 { font-size: 1.1em; margin: 24px 0 8px; color: var(--accent, #006A63); }
        p { margin: 8px 0; }
        ul, ol { margin: 8px 0; padding-left: 22px; }
        li { margin: 10px 0; }
        table.forms { border-collapse: collapse; width: 100%; }
        table.forms td { padding: 4px 6px 4px 0; border-bottom: 1px solid var(--line, #BEC9C6); vertical-align: middle; }
        table.forms td:last-child { padding-right: 0; text-align: right; width: 1%; }
        /* Words stay whole in the tables (the page breaks long words anywhere). For the four columns to fit
           a phone 411 px wide, the text is a little smaller and ▶ 🐢 narrower there. */
        table.forms { font-size: 16px; }
        table.forms td { overflow-wrap: normal; padding-right: 4px; }
        table.forms a.play { margin-left: 4px; padding-left: 9px; padding-right: 9px; }
        table.forms .plays a.play.slow { padding-left: 8px; padding-right: 8px; }
        .fr { font-weight: 600; white-space: nowrap; }
        .say { white-space: nowrap; }
        .ipa { opacity: 0.75; white-space: nowrap; }
        .tie { color: var(--accent, #006A63); font-weight: 700; }
        .muted { opacity: 0.75; }
        a.play { display: inline-block; margin: 2px 0 2px 6px; padding: 3px 14px; border-radius: 999px; text-decoration: none;
            background: var(--button, #CCE8E4); color: var(--on-button, #051F1D); }
    """.trimIndent()
}
