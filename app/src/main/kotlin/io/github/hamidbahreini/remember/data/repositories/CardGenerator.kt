package io.github.hamidbahreini.remember.data.repositories

import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeKind
import io.github.hamidbahreini.remember.review.template.CardSide
import io.github.hamidbahreini.remember.review.template.TemplateRenderer

/** Decides which cards a note makes. */
object CardGenerator {

    /**
     * The `ord` of every card that a note of [noteType] with these [fields] should have.
     *
     * - Standard types: one card per enabled template whose front shows something for this note
     *   (a "Picture → Word" card makes no sense for a note without a picture or a meaning).
     * - Cloze types: one card per cloze number in the text; `{{c1::…}}` is ord 0.
     */
    fun cardOrds(noteType: NoteTypeEntity, fields: Map<String, String>): List<Int> {
        val renderer = TemplateRenderer(noteType.fields)
        return when (noteType.kind) {
            NoteTypeKind.Standard -> noteType.templates.filter { template ->
                // The front "shows something" if it differs from the front of a note with all fields empty.
                template.enabled &&
                    renderer.render(template.front, fields, CardSide.Front).html != renderer.render(template.front, emptyMap(), CardSide.Front).html
            }.map { it.ord }

            NoteTypeKind.Cloze -> noteType.templates.firstOrNull()?.takeIf { it.enabled }?.let { template ->
                TemplateRenderer.clozeFields(template.front)
                    .flatMap { TemplateRenderer.clozeNumbers(fields[it].orEmpty()) }
                    .distinct().sorted().map { it - 1 }
            }.orEmpty()
        }
    }
}
