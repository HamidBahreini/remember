package io.github.hamidbahreini.remember.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.ui.screens.review.Attempt
import io.github.hamidbahreini.remember.data.entities.CardFlag
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckCounts
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.review.Interval
import io.github.hamidbahreini.remember.review.template.RenderedSide
import io.github.hamidbahreini.remember.ui.screens.deck.DeckIntroScreen
import io.github.hamidbahreini.remember.ui.screens.deck.DeckIntroUiState
import io.github.hamidbahreini.remember.ui.screens.review.ReviewCard
import io.github.hamidbahreini.remember.ui.screens.review.ReviewScreen
import io.github.hamidbahreini.remember.ui.screens.review.ReviewStage
import io.github.hamidbahreini.remember.ui.screens.review.ReviewUiState
import io.github.hamidbahreini.remember.srs.Rating
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The screens around a card. The card itself is a WebView, which host tests can't draw, so a stand-in
 * takes its place here; card content is checked on the emulator (CLAUDE.md, Definition of done).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class StudyScreenshotTest(private val variant: ScreenshotVariant) {
    private val standIn: @Composable (String, Modifier) -> Unit = { _, modifier ->
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("(card content: checked on the emulator)", color = MaterialTheme.colorScheme.outline)
        }
    }
    private val side = RenderedSide("", emptyList(), emptyList())
    private val card = ReviewCard(
        cardId = 1, noteId = 1, css = "", templateOrd = 0, front = side, back = side, showingBack = false,
        intervals = mapOf(
            Rating.Again to Interval(1.0, Interval.Unit.Minutes), Rating.Hard to Interval(6.0, Interval.Unit.Minutes),
            Rating.Good to Interval(10.0, Interval.Unit.Minutes), Rating.Easy to Interval(1.5, Interval.Unit.Months),
        ),
    )
    private val state = ReviewUiState(
        deckTitle = "01 être & avoir (présent)", language = DeckLanguage.French, stage = ReviewStage.Studying(card),
        newLeft = 14, learningLeft = 1, reviewsLeft = 0, canUndo = true, voice = VoiceStatus.Ready,
    )

    private fun review(name: String, state: ReviewUiState) = captureScreen(name, variant) {
        ReviewScreen(
            state = state, mediaDirectory = File("unused"), onShowAnswer = {}, onAnswer = {}, onUndo = {}, onReplay = {},
            onReplaySlowly = {}, onBury = {}, onSuspend = {}, onEditNote = {}, onFlag = {},
            onStartAttempt = {}, onStopAttempt = {}, onReplayBoth = {}, onAttemptProblemShown = {}, onOpenAppSettings = {}, onPlay = {}, onBack = {}, cardArea = standIn,
        )
    }

    @Test
    fun `the front of a card`() = review("review_front", state.copy(canUndo = false))

    @Test
    fun `the back of a card with a missing voice`() =
        review("review_back", state.copy(stage = ReviewStage.Studying(card.copy(showingBack = true)), voice = VoiceStatus.MissingData))

    // "Record and compare" shows on the answer side of a card with audio.
    private val withAudio = card.copy(showingBack = true, back = RenderedSide("", listOf(PlayItem.Tts("fr_FR", "je suis")), emptyList()))

    @Test
    fun `record and compare before an attempt`() = review("review_compare", state.copy(stage = ReviewStage.Studying(withAudio)))

    @Test
    fun `recording an attempt`() = review("review_compare_recording", state.copy(stage = ReviewStage.Studying(withAudio), attempt = Attempt.Recording(4)))

    @Test
    fun `after an attempt`() = review("review_compare_ready", state.copy(stage = ReviewStage.Studying(withAudio), attempt = Attempt.Ready))

    @Test
    fun `a flagged card`() = review("review_flagged", state.copy(stage = ReviewStage.Studying(card.copy(flag = CardFlag.Orange))))

    @Test
    fun `waiting for a learning card`() = review("review_waiting", state.copy(stage = ReviewStage.Waiting(secondsLeft = 359), newLeft = 0))

    @Test
    fun `nothing left for today`() = review("review_done", state.copy(stage = ReviewStage.Done, newLeft = 0, learningLeft = 0))

    @Test
    fun `the introduction of a lesson deck`() = captureScreen("deck_intro", variant) {
        DeckIntroScreen(
            state = DeckIntroUiState(
                deckTitle = "01 être & avoir (présent)", language = DeckLanguage.French, intro = side,
                counts = DeckCounts(newCards = 15, learning = 0, reviews = 0, total = 55), voice = VoiceStatus.Ready,
            ),
            mediaDirectory = File("unused"), onPlay = {}, onStudy = {}, onBack = {}, introArea = standIn,
        )
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
