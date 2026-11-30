package io.github.hamidbahreini.remember.review.template

/**
 * The colours a card page gets from the app, as `0xRRGGBB` numbers.
 *
 * They reach the card as CSS variables (`--text`, `--gender-m`, …), so the same note type CSS
 * works in the light and in the dark theme and follows my gender colour settings.
 */
data class CardColors(
    val text: Int,
    val line: Int,
    val accent: Int,
    val button: Int,
    val onButton: Int,
    val genderMasculine: Int,
    val genderFeminine: Int,
)

/** Builds the complete HTML page that the card view shows for one side of a card. */
object CardPage {
    /**
     * The page is loaded under this address. It is never contacted: the card view answers
     * every request itself, and only for files under [MediaPath].
     */
    const val BaseUrl = "https://appassets.androidplatform.net/"
    const val MediaPath = "/media/"

    /**
     * A second lock next to the card view's own rules: the page may only load pictures
     * from the app itself, and nothing else (no scripts, frames, fonts or media from anywhere).
     */
    private const val ContentPolicy = "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'"

    // The page background stays transparent: the app's own surface colour shows through.
    private const val BaseCss =
        "html, body { margin: 0; padding: 0; background: transparent; }" +
            " body { padding: 16px; overflow-wrap: anywhere; -webkit-text-size-adjust: 100%; }" +
            " img { max-width: 100%; height: auto; }" +
            // ▶ and 🐢 stay together (PlayLinks.buttons). This is the app's CSS, so it works for every note type.
            " .plays { white-space: nowrap; }" +
            " .plays a.play.slow { margin-left: 4px; padding-left: 12px; padding-right: 12px; }"

    /**
     * @param sideHtml the rendered side, from [TemplateRenderer]
     * @param css the CSS of the note type
     * @param templateOrd the position of the card's template; the card gets the classes `card` and `card1`, `card2`, …
     */
    fun build(sideHtml: String, css: String, colors: CardColors, templateOrd: Int = 0): String = buildString {
        append("<!DOCTYPE html><html dir=\"ltr\"><head><meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        append("<meta http-equiv=\"Content-Security-Policy\" content=\"").append(ContentPolicy).append("\">")
        append("<style>").append(variables(colors)).append(' ').append(BaseCss).append("</style>")
        append("<style>").append(safeCss(css)).append("</style>")
        append("</head><body><div class=\"card card").append(templateOrd + 1).append("\">")
        append(sideHtml)
        append("</div></body></html>")
    }

    private fun variables(colors: CardColors) =
        ":root { --text: ${hex(colors.text)}; --line: ${hex(colors.line)}; --accent: ${hex(colors.accent)};" +
            " --button: ${hex(colors.button)}; --on-button: ${hex(colors.onButton)};" +
            " --gender-m: ${hex(colors.genderMasculine)}; --gender-f: ${hex(colors.genderFeminine)}; }"

    // Not String.format: in a Persian locale it could write Persian digits.
    private fun hex(rgb: Int) = "#" + (rgb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

    /** CSS I can edit myself must not be able to close its own `<style>` block and add other HTML. */
    private fun safeCss(css: String) = css.replace("<", "\\3C ")
}
