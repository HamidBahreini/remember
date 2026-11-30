package io.github.hamidbahreini.remember.ui.editor

import io.github.hamidbahreini.remember.ui.screens.editor.ClozeEdit
import org.junit.Assert.assertEquals
import org.junit.Test

class ClozeEditTest {
    @Test
    fun `the selected words become the first gap`() {
        val text = "Je suis étudiant."
        assertEquals("Je {{c1::suis}} étudiant." to 15, ClozeEdit.wrap(text, 3, 7))
    }

    @Test
    fun `the next gap gets the next number, whatever the order of the selection`() {
        val text = "Je {{c1::suis}} allé au marché."
        assertEquals("Je {{c1::suis}} allé {{c2::au}} marché." to 31, ClozeEdit.wrap(text, 23, 21))
    }

    @Test
    fun `without a selection an empty gap is inserted and the cursor goes inside it`() {
        assertEquals("Nous {{c1::}}" to 11, ClozeEdit.wrap("Nous ", 5, 5))
    }

    @Test
    fun `a selection outside the text is kept inside it`() {
        assertEquals("{{c1::oui}}" to 11, ClozeEdit.wrap("oui", -2, 99))
    }
}
