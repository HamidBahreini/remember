package com.yaad.app.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import com.yaad.app.data.TestClock
import com.yaad.app.data.db.YaadDatabase
import com.yaad.app.data.entities.DeckLanguage
import com.yaad.app.data.repositories.DeckRepository
import com.yaad.app.data.repositories.LessonInstaller
import com.yaad.app.data.repositories.NoteRepository
import com.yaad.app.data.repositories.StudyRepository
import com.yaad.app.data.testDatabase
import com.yaad.app.media.tts.TtsEngine
import com.yaad.app.media.tts.VoiceStatus
import com.yaad.app.data.seed.BuiltInLessons
import com.yaad.app.review.CardAudioPlayer
import com.yaad.app.review.template.PlayItem
import com.yaad.app.review.template.PlayTap
import com.yaad.app.review.Interval
import com.yaad.app.settings.AppSettings
import com.yaad.app.ui.screens.deck.DeckIntroViewModel
import com.yaad.app.ui.screens.review.ReviewStage
import com.yaad.app.ui.screens.review.ReviewUiState
import com.yaad.app.ui.screens.review.ReviewViewModel
import com.yaad.srs.Rating
import com.yaad.srs.StudyCalendar
import java.io.File
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Studying the built-in lesson, with a voice that only writes down what it is asked to say. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReviewLogicTest {
    private class RecordingVoice(var status: VoiceStatus = VoiceStatus.Ready) : TtsEngine {
        // Written from the player's thread, read by the test.
        val spoken: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
        val rates: MutableList<Float> = java.util.Collections.synchronizedList(ArrayList())
        override suspend fun status(locale: String) = status
        override suspend fun speak(text: String, locale: String, rate: Float): Boolean {
            spoken += "$locale: $text"
            rates += rate
            return true
        }
        override fun stop() = Unit
    }

    private lateinit var db: YaadDatabase
    private lateinit var decks: DeckRepository
    private lateinit var study: StudyRepository
    private val voice = RecordingVoice()
    private lateinit var player: CardAudioPlayer
    private lateinit var settings: AppSettings
    private var lessonDeck = 0L

    @Before fun open() = kotlinx.coroutines.runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        settings = AppSettings(PreferenceDataStoreFactory.create { File(RuntimeEnvironment.getApplication().cacheDir, "review-${System.nanoTime()}.preferences_pb") })
        player = CardAudioPlayer(voice, settings) // after setMain: the player keeps the main dispatcher it is created with
        db = testDatabase(starterContent = true)
        decks = DeckRepository(db, TestClock)
        study = StudyRepository(db, TestClock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        // These tests are about the review screen, so the lesson's say-it cards come first here (the
        // lesson itself starts with listening cards; BuiltInLessonsTest checks that order).
        val sayItFirst = BuiltInLessons.EtreAvoirPresent.let { lesson -> lesson.copy(notes = lesson.notes.map { it.copy(cardOrder = listOf(0, 1)) }) }
        LessonInstaller(db, decks, NoteRepository(db, TestClock), settings).installMissing(listOf(sayItFirst))
        lessonDeck = db.deckDao().all().first { it.name.endsWith("(présent)") }.id
    }

    @After fun close() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun review(deckId: Long) = ReviewViewModel(study, decks, player, voice, TestClock, SavedStateHandle(mapOf("deckId" to deckId)))
    private fun ReviewUiState.cardId(): Long? = (stage as? ReviewStage.Studying)?.card?.cardId

    /** The voice is asked from another thread; this waits (in real time) until it has been. */
    private suspend fun awaitSpoken(count: Int = 1) = withContext(Dispatchers.Default) {
        withTimeout(5_000) { while (voice.spoken.size < count) delay(10) }
    }

    private suspend fun ReviewViewModel.awaitCard(showing: String): ReviewUiState =
        state.first { (it.stage as? ReviewStage.Studying)?.card?.side?.html?.contains(showing) == true }

    @Test
    fun `a say-it card shows the English cue, then the French with its audio and four intervals`() = runTest {
        val model = review(lessonDeck)
        var state = model.awaitCard("I am")
        assertEquals("01 être & avoir (présent)", state.deckTitle)
        assertEquals(Triple(15, 0, 0), Triple(state.newLeft, state.learningLeft, state.reviewsLeft))
        assertFalse(state.canUndo)
        assertEquals("nothing is read before the answer", emptyList<String>(), voice.spoken)
        val card = (state.stage as ReviewStage.Studying).card
        assertFalse(card.showingBack)
        assertFalse(card.side.html.contains("je suis"))
        assertEquals(Interval(1.0, Interval.Unit.Minutes), card.intervals[Rating.Again])
        assertEquals(Interval(10.0, Interval.Unit.Minutes), card.intervals[Rating.Good])
        assertEquals(Interval.Unit.Days, card.intervals.getValue(Rating.Easy).unit)

        model.showAnswer()
        state = model.awaitCard("je suis")
        assertTrue((state.stage as ReviewStage.Studying).card.showingBack)
        awaitSpoken()
        assertEquals(listOf("fr_FR: je suis"), voice.spoken.toList())

        model.replay()
        awaitSpoken(2)
        model.replay(slow = true)
        awaitSpoken(3)
        assertEquals(listOf("fr_FR: je suis", "fr_FR: je suis", "fr_FR: je suis"), voice.spoken.toList())
        assertEquals(listOf(0.85f, 0.85f, 0.6f), voice.rates.toList())
    }

    @Test
    fun `answering moves on, and undo brings the card back`() = runTest {
        val model = review(lessonDeck)
        model.awaitCard("I am")
        model.showAnswer()
        model.answer(Rating.Good)

        var state = model.awaitCard("you are")
        assertEquals(Triple(14, 1, 0), Triple(state.newLeft, state.learningLeft, state.reviewsLeft))
        assertTrue(state.canUndo)
        assertEquals(1, db.reviewLogDao().count())

        model.undo()
        state = model.awaitCard("I am")
        assertEquals(Triple(15, 0, 0), Triple(state.newLeft, state.learningLeft, state.reviewsLeft))
        assertFalse(state.canUndo)
        assertEquals(0, db.reviewLogDao().count())
    }

    @Test
    fun `hiding or setting a card aside shows the next one without an answer`() = runTest {
        val model = review(lessonDeck)
        val first = model.awaitCard("I am").cardId()
        model.bury()
        // Only that card is hidden: the note's other card (listening to "je suis") may come next.
        val second = model.state.first { it.cardId() != null && it.cardId() != first }.cardId()
        model.suspendCard()
        val state = model.state.first { it.cardId() != null && it.cardId() != first && it.cardId() != second }
        assertEquals(0, db.reviewLogDao().count())
        assertEquals(0, state.learningLeft)
        assertTrue(db.cardDao().byId(first!!)!!.buriedUntil != null)
        assertTrue(db.cardDao().byId(second!!)!!.suspended)
    }

    @Test
    fun `a listening card reads the French at once and shows no text`() = runTest {
        // Push the "say it" cards out of the way: answer the first one, so its "listen" card stays hidden today,
        // then look at a listening card directly.
        val listen = db.cardDao().inDecks(listOf(lessonDeck)).first { it.ord == 1 }
        val content = study.cardToShow(listen.id)!!
        assertEquals("je suis", content.note.fields["Word"])

        // Hide every card before it, so it is the next one.
        for (card in db.cardDao().inDecks(listOf(lessonDeck)).filter { it.id < listen.id }) study.setSuspended(card.id, true)
        val model = review(lessonDeck)
        val state = model.state.first { it.stage is ReviewStage.Studying }
        awaitSpoken()
        assertEquals(listOf("fr_FR: je suis"), voice.spoken.toList())
        val front = (state.stage as ReviewStage.Studying).card.side.html
        assertFalse(front.contains("I am") || front.contains(">je suis<"))
    }

    @Test
    fun `a deck without cards for today says so, and a missing voice is reported`() = runTest {
        voice.status = VoiceStatus.MissingData
        val model = review(db.deckDao().byName("English")!!.id)
        val state = model.state.first { it.stage == ReviewStage.Done && it.voice != null }
        assertEquals(VoiceStatus.MissingData, state.voice)
        assertEquals("English", state.deckTitle)
    }

    @Test
    fun `after the last card only learning cards are left, and the screen says when to come back`() = runTest {
        // Leave one card in the deck.
        val cards = db.cardDao().inDecks(listOf(lessonDeck))
        for (card in cards.drop(1)) study.setSuspended(card.id, true)
        val model = review(lessonDeck)
        model.awaitCard("I am")
        model.showAnswer()
        model.answer(Rating.Again) // back in one minute: shown early, because nothing else is left
        model.state.first { it.learningLeft == 1 && (it.stage as? ReviewStage.Studying)?.card?.showingBack == false }
        model.showAnswer()
        model.answer(Rating.Easy)
        assertEquals(ReviewStage.Done, model.state.first { it.stage == ReviewStage.Done }.stage)
    }

    @Test
    fun `the lesson introduction offers its text, its counts and its play buttons`() = runTest {
        val model = DeckIntroViewModel(decks, study, player, voice, SavedStateHandle(mapOf("deckId" to lessonDeck)))
        val state = model.state.first { it.intro != null && it.voice != null && it.counts.total > 0 }
        assertEquals("01 être & avoir (présent)", state.deckTitle)
        assertEquals(15, state.counts.newCards)
        assertEquals(58, state.counts.total)
        assertTrue(state.intro!!.html.contains("être and avoir in the present tense"))

        model.play(PlayTap(state.intro!!.playItems.first(), slow = true))
        awaitSpoken()
        assertEquals(listOf("fr_FR: je suis"), voice.spoken.toList())
        assertEquals(listOf(0.6f), voice.rates.toList())
    }

    @Test
    fun `French is read at the speed from Settings, and the slow button at 0_6`() = runTest {
        val first = PlayItem.Tts("fr_FR", "je suis")
        // The next play would stop this one, so each waits until it was spoken.
        suspend fun play(item: PlayItem, slow: Boolean = false) {
            val before = voice.spoken.size
            player.play(listOf(item), slow)
            awaitSpoken(before + 1)
        }
        play(first)
        play(first, slow = true)
        settings.setSpeechSpeed(DeckLanguage.French, 120)
        play(first)
        play(PlayItem.Tts("en_US", "I am")) // English keeps its own speed
        play(PlayItem.Tts("und", "?")) // a language without a setting: normal speed
        settings.setSpeechSpeed(DeckLanguage.French, 50)
        play(first, slow = true) // never faster than the normal speed
        assertEquals(listOf(0.85f, 0.6f, 1.2f, 1.0f, 1.0f, 0.5f), voice.rates.toList())
    }
}
