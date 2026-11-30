package io.github.hamidbahreini.remember.ui.screens.editor

import io.github.hamidbahreini.remember.review.template.TemplateRenderer

/** The "[…]" button of a gap sentence: turns the selected words into a gap. */
object ClozeEdit {

    /**
     * Wraps the text from [start] to [end] in `{{cN::…}}`, with N one higher than the highest gap number
     * already in [text]. Without a selection an empty gap is inserted at the cursor.
     *
     * @return the new text and the new cursor position (inside the gap when it is empty, after it otherwise)
     */
    fun wrap(text: String, start: Int, end: Int): Pair<String, Int> {
        val from = minOf(start, end).coerceIn(0, text.length)
        val to = maxOf(start, end).coerceIn(0, text.length)
        val number = (TemplateRenderer.clozeNumbers(text).maxOrNull() ?: 0) + 1
        val selected = text.substring(from, to)
        val opening = "{{c$number::"
        val gap = "$opening$selected}}"
        val cursor = if (selected.isEmpty()) from + opening.length else from + gap.length
        return (text.substring(0, from) + gap + text.substring(to)) to cursor
    }
}
