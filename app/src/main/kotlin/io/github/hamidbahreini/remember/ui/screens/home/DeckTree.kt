package io.github.hamidbahreini.remember.ui.screens.home

import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckCounts

/**
 * One line of the deck list.
 *
 * @property name the full name, for example "Français::Verbes"
 * @property title what the line shows: the name without the part of the deck it sits under ("Verbes")
 * @property depth 0 for a top-level deck, 1 for a sub-deck, …
 * @property counts today's cards, sub-decks included
 */
data class DeckRow(
    val id: Long,
    val name: String,
    val title: String,
    val depth: Int,
    val language: DeckLanguage,
    val presetId: Long,
    val counts: DeckCounts,
    /** The deck has an introduction (a lesson's explanation) to show before studying. */
    val hasIntro: Boolean = false,
)

object DeckTree {
    private val NoCards = DeckCounts(newCards = 0, learning = 0, reviews = 0, total = 0)

    /**
     * The decks as lines of a tree: every deck directly under the deck it belongs to, sorted by name.
     * A deck whose parent doesn't exist ("French::Old" without "French") is shown with its whole name.
     */
    fun rows(decks: List<DeckEntity>, counts: Map<Long, DeckCounts>): List<DeckRow> {
        val byName = decks.associateBy { it.name }
        return decks
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name.replace("::", "\u0001") }) // parents before sub-decks
            .map { deck ->
                val parts = deck.name.split("::")
                // The nearest ancestor that exists as a deck.
                val parentParts = (parts.size - 1 downTo 1).firstOrNull { parts.take(it).joinToString("::") in byName } ?: 0
                val depth = (1..parentParts).count { parts.take(it).joinToString("::") in byName }
                DeckRow(
                    id = deck.id,
                    name = deck.name,
                    title = parts.drop(parentParts).joinToString("::"),
                    depth = depth,
                    language = deck.language,
                    presetId = deck.configId,
                    counts = counts[deck.id] ?: NoCards,
                    hasIntro = deck.description.isNotBlank(),
                )
            }
    }
}
