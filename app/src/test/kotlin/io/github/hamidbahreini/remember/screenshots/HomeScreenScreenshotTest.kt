package io.github.hamidbahreini.remember.screenshots

import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.hamidbahreini.remember.data.repositories.GoalStatus
import io.github.hamidbahreini.remember.settings.DailyGoal
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckCounts
import io.github.hamidbahreini.remember.data.repositories.DeckDeletion
import io.github.hamidbahreini.remember.ui.screens.home.CreateDeckDialog
import io.github.hamidbahreini.remember.ui.screens.home.DeckNameProblem
import io.github.hamidbahreini.remember.ui.screens.home.DeckRow
import io.github.hamidbahreini.remember.ui.screens.home.DeleteDeckDialog
import io.github.hamidbahreini.remember.ui.screens.home.ExamCountdown
import io.github.hamidbahreini.remember.ui.screens.home.ExamDateDialog
import io.github.hamidbahreini.remember.ui.screens.home.HomeScreen
import io.github.hamidbahreini.remember.ui.screens.home.HomeUiState
import io.github.hamidbahreini.remember.ui.screens.home.RenameDeckDialog
import io.github.hamidbahreini.remember.data.backup.BackupAlert
import java.time.Instant
import java.time.LocalDate
import java.util.TimeZone
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Sample data for the screenshots of the Home screen and its dialogs. */
object HomeSamples {
    val presets = listOf(DeckConfigEntity(id = 2, name = "English", newPerDay = 5), DeckConfigEntity(id = 1, name = "Français", newPerDay = 15))

    private fun deck(id: Long, name: String, title: String, depth: Int, language: DeckLanguage, new: Int, learning: Int, reviews: Int, total: Int) =
        DeckRow(id, name, title, depth, language, presetId = if (language == DeckLanguage.English) 2 else 1, DeckCounts(new, learning, reviews, total))

    val french = deck(1, "Français", "Français", 0, DeckLanguage.French, new = 15, learning = 3, reviews = 42, total = 1280)
    val decks = listOf(
        deck(2, "English", "English", 0, DeckLanguage.English, new = 5, learning = 0, reviews = 12, total = 310),
        french,
        deck(3, "Français::Verbes", "Verbes", 1, DeckLanguage.French, new = 4, learning = 1, reviews = 9, total = 150),
        deck(4, "Français::Verbes::01 être & avoir (présent)", "01 être & avoir (présent)", 2, DeckLanguage.French, new = 0, learning = 0, reviews = 0, total = 1),
        deck(5, "واژه‌های دشوار", "واژه‌های دشوار", 0, DeckLanguage.Other, new = 0, learning = 0, reviews = 0, total = 0),
    )
}

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class HomeScreenScreenshotTest(private val variant: ScreenshotVariant) {
    init {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC")) // times are shown in the phone's time zone
    }

    private fun home(name: String, state: HomeUiState) = captureScreen(name, variant) {
        HomeScreen(
            state = state, versionName = "0.1.0",
            onOpenSettings = {}, onOpenBackup = {}, onOpenNoteTypes = {}, onOpenStats = {}, onOpenDeck = {}, onNewDeck = {}, onAddSubDeck = {}, onAddNote = {}, onRename = {}, onOptions = {}, onDelete = {}, onExamDate = {},
            onBrowse = {},
        )
    }

    private val today = LocalDate.of(2026, 11, 28)
    private val examDay = LocalDate.of(2027, 6, 15)

    @Test
    fun home() = home(
        "home",
        HomeUiState(
            decks = HomeSamples.decks, presets = HomeSamples.presets, exam = ExamCountdown.until(examDay, today),
            goal = GoalStatus(DailyGoal(), met = false, cardsLeft = 23, answersToday = 56, millisToday = 480_000, streak = 12),
        ),
    )

    @Test
    fun `Google's access to Drive was removed`() = home(
        "home_backup_reconnect",
        HomeUiState(decks = HomeSamples.decks.take(3), presets = HomeSamples.presets, backupAlert = BackupAlert.DriveReconnect),
    )

    @Test
    fun `no upload to Drive for days`() = home(
        "home_backup_stale",
        HomeUiState(
            decks = HomeSamples.decks.take(3), presets = HomeSamples.presets, exam = ExamCountdown.until(examDay, today),
            backupAlert = BackupAlert.DriveStale(3, Instant.parse("2026-11-25T03:14:00Z"), Instant.parse("2026-11-01T10:00:00Z")),
        ),
    )

    @Test
    fun `a fresh install offers to restore a backup`() = home(
        "home_restore_offer",
        HomeUiState(
            decks = HomeSamples.decks.take(2).map { it.copy(counts = DeckCounts(0, 0, 0, 0)) }, presets = HomeSamples.presets,
            goal = GoalStatus(DailyGoal(), met = false, cardsLeft = 0, answersToday = 0, millisToday = 0, streak = 0), offerRestore = true,
        ),
    )

    @Test
    fun `home after the exam date`() =
        home("home_exam_passed", HomeUiState(decks = HomeSamples.decks.take(2), presets = HomeSamples.presets, exam = ExamCountdown.until(today.minusDays(3), today)))

    @Test
    fun `exam date dialog`() = captureScreen("exam_date", variant) {
        ExamDateDialog(current = examDay, today = today, onPick = {}, onDismiss = {})
    }

    @Test
    fun `home without decks`() = home("home_empty", HomeUiState(decks = emptyList(), presets = HomeSamples.presets))

    @Test
    fun `new deck dialog`() = captureScreen("deck_create", variant) {
        CreateDeckDialog(parent = null, presets = HomeSamples.presets, onCreate = { _, _, _ -> null }, onDismiss = {})
    }

    @Test
    fun `new sub-deck dialog with a name that is taken`() = captureScreen("deck_create_sub_taken", variant) {
        CreateDeckDialog(
            parent = HomeSamples.decks[2], presets = HomeSamples.presets, onCreate = { _, _, _ -> null }, onDismiss = {},
            initialProblem = DeckNameProblem.Taken,
        )
    }

    @Test
    fun `rename dialog`() = captureScreen("deck_rename", variant) {
        RenameDeckDialog(deck = HomeSamples.decks[2], onRename = { null }, onDismiss = {})
    }

    @Test
    fun `delete dialog for an empty deck with sub-decks`() = captureScreen("deck_delete", variant) {
        DeleteDeckDialog(deck = HomeSamples.decks.last(), contents = DeckDeletion(subDecks = 2, cards = 0, notes = 0), onDelete = {}, onDismiss = {})
    }

    @Test
    fun `a deck with cards can't be deleted yet`() = captureScreen("deck_delete_blocked", variant) {
        DeleteDeckDialog(deck = HomeSamples.french, contents = DeckDeletion(subDecks = 2, cards = 1280, notes = 640), onDelete = {}, onDismiss = {})
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
