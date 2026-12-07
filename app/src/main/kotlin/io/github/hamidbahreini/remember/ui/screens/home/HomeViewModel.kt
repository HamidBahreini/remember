package io.github.hamidbahreini.remember.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hamidbahreini.remember.data.backup.BackupAlert
import io.github.hamidbahreini.remember.data.backup.BackupAlerts
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckDeletion
import io.github.hamidbahreini.remember.data.repositories.DeckNotEmptyException
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.InvalidDeckNameException
import io.github.hamidbahreini.remember.data.repositories.NameTakenException
import io.github.hamidbahreini.remember.data.repositories.GoalStatus
import io.github.hamidbahreini.remember.data.repositories.StatsRepository
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.settings.AppSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * @property decks null while the list is still being read
 * @property exam my exam date with the days left, or null while no date is set
 */
data class HomeUiState(
    val decks: List<DeckRow>? = null,
    val presets: List<DeckConfigEntity> = emptyList(),
    val exam: ExamCountdown? = null,
    /** Today against my daily goal, and my streak (SPEC §5.6). */
    val goal: GoalStatus? = null,
    /** A backup problem I must act on, or one that lasted more than 2 days (SPEC §9.1). */
    val backupAlert: BackupAlert? = null,
    /** A new installation (no study of mine yet): Home offers to restore a backup, until I say "Not now" (SPEC §9.1). */
    val offerRestore: Boolean = false,
)

/** @property daysLeft 0 on the exam day, negative after it */
data class ExamCountdown(val date: LocalDate, val daysLeft: Long) {
    companion object {
        fun until(date: LocalDate, today: LocalDate) = ExamCountdown(date, ChronoUnit.DAYS.between(today, date))
    }
}

/** Why a deck name was not accepted. */
enum class DeckNameProblem { Empty, HasSeparator, Taken }

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val decks: DeckRepository,
    private val study: StudyRepository,
    private val settings: AppSettings,
    private val stats: StatsRepository,
    private val clock: Clock,
    alerts: BackupAlerts,
) : ViewModel() {
    /** Raised when the screen comes back to the front: a new study day may have started. */
    private val refreshes = MutableStateFlow(0)

    private val decksAndGoal =
        combine(decks.observeDecks(), decks.observePresets(), settings.examDate, study.observeStudyChanges(), refreshes) { deckList, presets, examDate, _, _ ->
            // The countdown counts calendar days in the phone's time zone.
            val today = LocalDate.now(clock.withZone(ZoneId.systemDefault()))
            HomeUiState(
                decks = DeckTree.rows(deckList, study.deckCounts()),
                presets = presets,
                exam = examDate?.let { ExamCountdown.until(it, today) },
                // Looking at today's goal here also records the day once the goal is met.
                goal = stats.goalStatus(),
            )
        }

    private val restoreOffer = combine(decks.observeHoldsMyStudy(), settings.restoreOfferDismissed) { mine, dismissed -> !mine && !dismissed }

    val state: StateFlow<HomeUiState> =
        // The alert is looked at again whenever the screen comes back: "more than 2 days" may have passed meanwhile.
        combine(decksAndGoal, alerts.health, refreshes, restoreOffer) { home, health, _, offer ->
            home.copy(backupAlert = BackupAlerts.alert(health, clock.instant()), offerRestore = offer)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun refresh() {
        refreshes.value++
    }

    /** "Not now" on the offer to restore a backup: it doesn't come back on this installation. */
    fun dismissRestoreOffer() {
        viewModelScope.launch { settings.setRestoreOfferDismissed() }
    }

    /** Stores my exam date; null removes it. */
    fun setExamDate(date: LocalDate?) {
        viewModelScope.launch { settings.setExamDate(date) }
    }

    /** Creates a deck, inside [parentName] if given. Returns null if it worked, else what is wrong with the name. */
    suspend fun createDeck(title: String, parentName: String?, language: DeckLanguage, presetId: Long): DeckNameProblem? =
        withName(title, parentName) { decks.createDeck(it, language, presetId) }

    /** Renames the deck to [title]; it stays under the same parent deck. */
    suspend fun renameDeck(deck: DeckRow, title: String): DeckNameProblem? =
        withName(title, deck.name.removeSuffix(deck.title).removeSuffix("::").ifEmpty { null }) { decks.renameDeck(deck.id, it) }

    suspend fun deletionPreview(deckId: Long): DeckDeletion = decks.deletionPreview(deckId)

    /** Deletes a deck without cards. A deck with cards is left alone (the dialog has already said why). */
    suspend fun deleteDeck(deckId: Long) {
        try {
            decks.deleteDeck(deckId)
        } catch (_: DeckNotEmptyException) {
            // A card was added between the question and the answer; nothing is deleted.
        }
    }

    private suspend fun withName(title: String, parentName: String?, action: suspend (String) -> Unit): DeckNameProblem? {
        val clean = title.trim()
        if (clean.isEmpty()) return DeckNameProblem.Empty
        // "::" separates a deck from its sub-deck; sub-decks are made with "Add sub-deck" instead of typing it.
        if ("::" in clean) return DeckNameProblem.HasSeparator
        return try {
            action(if (parentName == null) clean else "$parentName::$clean")
            null
        } catch (_: NameTakenException) {
            DeckNameProblem.Taken
        } catch (_: InvalidDeckNameException) {
            DeckNameProblem.Empty
        }
    }
}
