package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.seed.Lesson
import io.github.hamidbahreini.remember.review.template.CardFaces
import io.github.hamidbahreini.remember.review.template.PlayItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/**
 * Every card of an installed lesson renders without problems, with French audio where it should and none before
 * the answer where the card asks me to say the French. Host tests can't draw card content, so this checks the HTML.
 */
internal suspend fun assertEveryCardRenders(db: RememberDatabase, notes: NoteRepository, lesson: Lesson) {
    val cloze = Regex("""\{\{c(\d+)::([^}]+)\}\}""")
    fun plain(html: String) = html.replace(Regex("<[^>]+>"), "")
    val types = notes.noteTypes().associateBy { it.id }
    for (lessonNote in lesson.notes) {
        val note = db.noteDao().byGuid(lessonNote.guid)!!
        val type = types.getValue(note.noteTypeId)
        for (card in db.cardDao().ofNote(note.id)) {
            val faces = CardFaces.render(type, note.fields, card.ord, "fr_FR")!!
            val name = "${lessonNote.guid.substringAfterLast(':')} card ${card.ord}"
            assertEquals(name, emptyList<String>(), faces.front.problems + faces.back.problems)
            val spoken = (faces.front.playItems + faces.back.playItems).filterIsInstance<PlayItem.Tts>()
            assertTrue("$name: audio", spoken.isNotEmpty() && spoken.all { it.locale == "fr_FR" && "{{" !in it.text })
            when (type.builtInKey) {
                "french-word" -> {
                    val word = note.fields.getValue("Word")
                    // An example sentence is read aloud on the back, without the bold and with an ordinary space.
                    val sentence = note.fields["Sentence"]?.takeIf { it.isNotEmpty() }?.let { PlayItem.Tts("fr_FR", plain(it).replace('\u00A0', ' ')) }
                    if (card.ord == 0) { // say it: the cue, no French and no audio before the answer
                        assertTrue(name, faces.front.html.contains(note.fields.getValue("Meaning")) && !faces.front.html.contains(">$word<"))
                        assertTrue(name, faces.front.playItems.isEmpty())
                        assertEquals(name, listOfNotNull(PlayItem.Tts("fr_FR", word), sentence), faces.back.playItems)
                    } else { // listen: the audio, no text before the answer
                        assertEquals(name, listOf(PlayItem.Tts("fr_FR", word)), faces.front.playItems)
                        assertFalse(name, plain(faces.front.html).contains(note.fields.getValue("Meaning")))
                    }
                    assertTrue(name, faces.back.html.contains(note.fields.getValue("IPA")))
                }
                "cloze" -> {
                    assertTrue(name, faces.front.html.contains("[...]") && faces.front.html.contains(note.fields.getValue("Meaning")))
                    assertTrue(name, faces.front.playItems.isEmpty())
                    val full = note.fields.getValue("Text").replace(cloze, "$2").replace('\u00A0', ' ')
                    assertEquals(name, listOf(PlayItem.Tts("fr_FR", full)), faces.back.playItems)
                }
                "minimal-pair" -> {
                    val (heard, meaning, other) = if (card.ord == 0) Triple("WordA", "MeaningA", "MeaningB") else Triple("WordB", "MeaningB", "MeaningA")
                    assertEquals(name, listOf(PlayItem.Tts("fr_FR", note.fields.getValue(heard))), faces.front.playItems)
                    assertTrue(name, faces.front.html.contains(note.fields.getValue("WordA")) && faces.front.html.contains(note.fields.getValue("WordB")))
                    assertFalse(name, faces.front.html.contains(note.fields.getValue("MeaningA")))
                    assertTrue(name, faces.back.html.contains(note.fields.getValue(meaning)) && !faces.back.html.contains(">${note.fields.getValue(other)}<"))
                }
                "phrase" -> { // what do you say: the situation, no French and no audio before the answer
                    val phrase = note.fields.getValue("Phrase")
                    assertTrue(name, faces.front.html.contains(note.fields.getValue("Situation")) && !faces.front.html.contains(phrase))
                    assertTrue(name, faces.front.playItems.isEmpty())
                    assertEquals(name, listOf(PlayItem.Tts("fr_FR", phrase.replace('\u00A0', ' '))), faces.back.playItems)
                }
                else -> error("$name: a note type the lesson checks don't know")
            }
        }
    }
}
