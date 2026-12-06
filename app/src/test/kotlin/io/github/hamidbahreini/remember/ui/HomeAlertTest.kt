package io.github.hamidbahreini.remember.ui

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runComposeUiTest
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.backup.BackupAlert
import io.github.hamidbahreini.remember.screenshots.HomeSamples
import io.github.hamidbahreini.remember.ui.screens.home.HomeScreen
import io.github.hamidbahreini.remember.ui.screens.home.HomeUiState
import io.github.hamidbahreini.remember.ui.theme.RememberTheme
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Home's backup alert when it comes while Home is open. That is the usual case: opening the app lets an upload that
 * waited (Battery Saver, no network while the app was closed) run at once, and it finds the problem a second later.
 * On the phone the card then came above the top of the list, out of sight (2026-12-06).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class HomeAlertTest {
    private val app = RuntimeEnvironment.getApplication()
    private val alertTitle = app.getString(R.string.home_backup_reconnect_title)

    // Many decks, so the list can scroll.
    private val decks = (1L..30L).map { id -> HomeSamples.french.copy(id = id, name = "Deck $id", title = "Deck $id") }

    @Before
    fun registerActivity() {
        // The screen is shown in a plain activity, which the app's manifest doesn't list.
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }

    @Test
    fun `an alert that comes while Home is open is seen at the top`() = runComposeUiTest {
        var state by mutableStateOf(HomeUiState(decks = decks, presets = HomeSamples.presets))
        setContent { RememberTheme { Home(state) } }
        onNodeWithText(app.getString(R.string.exam_set_title)).assertIsDisplayed()

        state = state.copy(backupAlert = BackupAlert.DriveReconnect)

        onNodeWithText(alertTitle).assertIsDisplayed()
        onNodeWithText(app.getString(R.string.exam_set_title)).assertIsDisplayed()
    }

    @Test
    fun `the offer to restore that comes while Home is open is seen at the top`() = runComposeUiTest {
        var state by mutableStateOf(HomeUiState(decks = decks, presets = HomeSamples.presets))
        setContent { RememberTheme { Home(state) } }
        onNodeWithText(app.getString(R.string.exam_set_title)).assertIsDisplayed()

        state = state.copy(offerRestore = true) // the last note was deleted

        onNodeWithText(app.getString(R.string.home_restore_offer_title)).assertIsDisplayed()
    }

    @Test
    fun `an alert doesn't move a list I scrolled down`() = runComposeUiTest {
        var state by mutableStateOf(HomeUiState(decks = decks, presets = HomeSamples.presets))
        setContent { RememberTheme { Home(state) } }
        // Item 12: the exam card and the deck header come first, so "Deck 11" is at the top.
        onNode(hasScrollToIndexAction()).performScrollToIndex(12)
        onNodeWithText("Deck 11").assertIsDisplayed()

        state = state.copy(backupAlert = BackupAlert.DriveReconnect)

        // The same decks are still in front; the alert waits at the top of the list.
        onNodeWithText("Deck 11").assertIsDisplayed()
        assertTrue(onAllNodesWithText(alertTitle).fetchSemanticsNodes().isEmpty())
    }
}

@Composable
private fun Home(state: HomeUiState) = HomeScreen(
    state = state, versionName = "0.1.0",
    onOpenSettings = {}, onOpenBackup = {}, onOpenNoteTypes = {}, onOpenStats = {}, onOpenDeck = {}, onNewDeck = {}, onAddSubDeck = {}, onAddNote = {},
    onRename = {}, onOptions = {}, onDelete = {}, onExamDate = {}, onBrowse = {},
)
