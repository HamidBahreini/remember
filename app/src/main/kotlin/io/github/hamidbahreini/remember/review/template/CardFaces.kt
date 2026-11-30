package io.github.hamidbahreini.remember.review.template

import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeKind

/** Both rendered sides of one card. */
data class CardFaces(val front: RenderedSide, val back: RenderedSide) {
    companion object {
        /**
         * Renders the card number [ord] of a note with these [fields].
         *
         * For a standard type, [ord] is the template's `ord`. For a cloze type every card uses the
         * first template, and [ord] + 1 is the cloze number (`{{c1::…}}` is ord 0).
         * [ttsLocale] is the language of the card's deck, used by `{{tts:Field}}`.
         * Returns null if the note type has no such template.
         */
        fun render(noteType: NoteTypeEntity, fields: Map<String, String>, ord: Int, ttsLocale: String = PlayItem.Tts.DefaultLocale): CardFaces? {
            val cloze = noteType.kind == NoteTypeKind.Cloze
            val template = (if (cloze) noteType.templates.firstOrNull() else noteType.templates.firstOrNull { it.ord == ord }) ?: return null
            val clozeNumber = if (cloze) ord + 1 else null
            val renderer = TemplateRenderer(noteType.fields, ttsLocale)
            val front = renderer.render(template.front, fields, CardSide.Front, clozeNumber)
            val back = renderer.render(template.back, fields, CardSide.Back, clozeNumber, frontSide = front)
            return CardFaces(front, back)
        }
    }
}
