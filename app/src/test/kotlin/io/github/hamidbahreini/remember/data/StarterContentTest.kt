package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.srs.NewCardOrder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StarterContentTest {

    @Test
    fun `a new database has the two presets, each with a deck`() = runTest {
        val db = testDatabase(starterContent = true)
        try {
            val presets = db.deckConfigDao().all().associateBy { it.name }
            assertEquals(setOf("Français", "English"), presets.keys)

            val french = presets.getValue("Français")
            assertEquals(15, french.newPerDay)
            assertEquals(NewCardOrder.Added, french.newCardOrder)
            val english = presets.getValue("English")
            assertEquals(5, english.newPerDay)

            // Everything else has the normal default values.
            assertEquals(DeckConfigEntity(name = "x"), french.copy(id = 0, name = "x"))
            assertEquals(DeckConfigEntity(name = "x", newPerDay = 5), english.copy(id = 0, name = "x"))

            val decks = db.deckDao().all().associateBy { it.name }
            assertEquals(setOf("Français", "English"), decks.keys)
            assertEquals(DeckLanguage.French, decks.getValue("Français").language)
            assertEquals(french.id, decks.getValue("Français").configId)
            assertEquals(DeckLanguage.English, decks.getValue("English").language)
            assertEquals(english.id, decks.getValue("English").configId)
            assertTrue(decks.values.all { it.createdAt == TestNow })
        } finally {
            db.close()
        }
    }

    @Test
    fun `a test database without starter content is empty`() = runTest {
        val db = testDatabase(starterContent = false)
        try {
            assertTrue(db.deckConfigDao().all().isEmpty() && db.deckDao().all().isEmpty())
        } finally {
            db.close()
        }
    }
}
