package io.github.hamidbahreini.remember.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import io.github.hamidbahreini.remember.media.FakeVoiceRecorder
import io.github.hamidbahreini.remember.media.sound.AttemptFiles
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.media.RecordingSoundPlayer
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.TestNow
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardFlag
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.LessonInstaller
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.StatsRepository
import io.github.hamidbahreini.remember.data.repositories.StudyCalendarProvider
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.data.seed.BuiltInLessons
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.review.Interval
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.ui.screens.deck.DeckIntroViewModel
import io.github.hamidbahreini.remember.ui.screens.review.AttemptProblem
import io.github.hamidbahreini.remember.ui.screens.review.Attempt
import io.github.hamidbahreini.remember.ui.screens.review.ReviewStage
import io.github.hamidbahreini.remember.ui.screens.review.ReviewUiState
import io.github.hamidbahreini.remember.ui.screens.review.ReviewViewModel
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.io.File
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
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

    private lateinit var db: RememberDatabase
    private lateinit var decks: DeckRepository
    private lateinit var study: StudyRepository
    private lateinit var stats: StatsRepository
    private val voice = RecordingVoice()
    private lateinit var player: CardAudioPlayer
    private lateinit var attempts: AttemptFiles
    private val sound = RecordingSoundPlayer()
    private val recorder = FakeVoiceRecorder()
    private lateinit var settings: AppSettings
    private var lessonDeck = 0L

    @Before fun open() = kotlinx.coroutines.runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        settings = AppSettings(PreferenceDataStoreFactory.create { File(RuntimeEnvironment.getApplication().cacheDir, "review-${System.nanoTime()}.preferences_pb") })
        attempts = AttemptFiles(RuntimeEnvironment.getApplication())
        player = CardAudioPlayer(voice, settings, sound, MediaFiles(RuntimeEnvironment.getApplication())) // after setMain: the player keeps the main dispatcher it is created with
        db = testDatabase(starterContent = true)
        decks = DeckRepository(db, TestClock)
        val calendars = StudyCalendarProvider { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        study = StudyRepository(db, TestClock, calendars)
        stats = StatsRepository(db, study, settings, calendars, TestClock)
        // These tests are about the review screen, so the lesson's say-it cards come first here (the
        // lesson itself starts with listening cards; BuiltInLessonsTest checks that order).
        val sayItFirst = BuiltInLessons.EtreAvoirPresent.let { lesson -> lesson.copy(notes = lesson.notes.map { it.copy(cardOrder = listOf(0, 1)) }) }
        LessonInstaller(db, decks, NoteRepository(db, TestClock), settings).installMissing(listOf(sayItFirst))
        lessonDeck = db.deckDao().all().first { it.name.endsWith("(présent)") }.id
    }

    private val models = TestViewModels()

    @After fun close() {
        models.finish()
        db.close()
        Dispatchers.resetMain()
    }

    private fun review(deckId: Long, studying: StudyRepository = study, clock: java.time.Clock = TestClock) =
        models.track(ReviewViewModel(studying, decks, player, voice, recorder, attempts, stats, settings, clock, SavedStateHandle(mapOf("deckId" to deckId))))

    /**
     * [runTest] for the countdown tests. Their clock moves only when the test moves it, so a countdown still running
     * when the test ends (after a failed check, for example) would make runTest's final "run what is left" go on
     * forever, and a failure would never be reported. The models are stopped first.
     */
    private fun countdownTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            models.finish()
        }
    }

    /** A clock the test moves by hand. */
    private class MovingClock(var now: java.time.Instant) : java.time.Clock() {
        override fun instant(): java.time.Instant = now
        override fun getZone(): java.time.ZoneId = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?): java.time.Clock = this
    }
    private fun ReviewUiState.cardId(): Long? = (stage as? ReviewStage.Studying)?.card?.cardId

    /** Waits up to 5 seconds of real time: the database answers on threads of its own. */
    private suspend fun <T> inRealTime(block: suspend () -> T): T = withContext(Dispatchers.Default) { withTimeout(5_000) { block() } }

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
    fun `a flag stays with the card, which stays on screen`() = runTest {
        val model = review(lessonDeck)
        val card = model.awaitCard("I am").cardId()!!
        model.setFlag(CardFlag.Orange)
        model.state.first { (it.stage as? ReviewStage.Studying)?.card?.flag == CardFlag.Orange }
        assertEquals(card, model.state.value.cardId())
        assertEquals(2, db.cardDao().byId(card)!!.flag)
        model.setFlag(null)
        model.state.first { (it.stage as? ReviewStage.Studying)?.card?.flag == null }
        assertEquals(0, db.cardDao().byId(card)!!.flag)
    }

    @Test
    fun `record and compare - the model audio, then my attempt, only the latest, and nothing is kept after the session`() = runTest {
        val model = review(lessonDeck)
        val card = model.awaitCard("I am").cardId()!!
        val mine = attempts.of(card)

        // Only on the answer side.
        model.startAttempt()
        assertEquals(Attempt.None, model.state.value.attempt)
        model.showAnswer()
        awaitSpoken()

        recorder.content = "first try".toByteArray()
        model.startAttempt()
        assertEquals(Attempt.Recording(0), model.state.value.attempt)
        assertFalse(mine.exists()) // not there until it is recorded
        model.stopAttempt()
        assertEquals(Attempt.Ready, model.state.value.attempt)
        assertEquals("first try", mine.readText())
        awaitSpoken(2) // the model is read again …
        withContext(Dispatchers.Default) { withTimeout(5_000) { while (sound.played.isEmpty()) delay(10) } }
        assertEquals(listOf(mine.name to 1f), sound.played.toList()) // … and then my attempt plays

        // A second attempt replaces the first; one that records nothing keeps the last one.
        recorder.content = "second try".toByteArray()
        model.startAttempt()
        model.stopAttempt()
        assertEquals("second try", mine.readText())
        recorder.nextLength = null
        model.startAttempt()
        model.stopAttempt()
        assertEquals(AttemptProblem.NothingRecorded, model.state.value.attemptProblem)
        assertEquals(Attempt.Ready, model.state.value.attempt)
        assertEquals("second try", mine.readText())
        recorder.nextLength = 1_500

        val played = sound.played.size
        model.replayBoth()
        withContext(Dispatchers.Default) { withTimeout(5_000) { while (sound.played.size <= played) delay(10) } }

        // The next card starts without an attempt.
        model.answer(Rating.Good)
        val next = model.state.first { it.cardId() != null && it.cardId() != card }
        assertEquals(Attempt.None, next.attempt)
        assertEquals(listOf(mine.name), mine.parentFile!!.list()!!.toList())
        // Attempts are in the cache, never in the media folder, and gone when the session ends.
        assertTrue(mine.path.startsWith(RuntimeEnvironment.getApplication().cacheDir.path))
        ReviewViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }.invoke(model)
        assertFalse(mine.exists())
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
    fun `with learn ahead set to 20 minutes, a learning card is shown early once nothing else is left`() = runTest {
        settings.setLearnAheadMinutes(20)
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
    fun `with learn ahead off, the screen counts down to the next learning card and shows it when it is due`() = countdownTest {
        assertEquals(0, settings.learnAheadMinutes.first()) // the default
        val main = UnconfinedTestDispatcher()
        Dispatchers.setMain(main)
        val clock = MovingClock(TestNow)
        val studying = StudyRepository(db, clock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        val cards = db.cardDao().inDecks(listOf(lessonDeck))
        for (card in cards.drop(1)) study.setSuspended(card.id, true)
        val model = review(lessonDeck, studying, clock)
        model.awaitCard("I am")
        model.showAnswer()
        model.answer(Rating.Again) // back in one minute, and nothing else is left
        assertEquals(ReviewStage.Waiting(60), model.state.first { it.stage is ReviewStage.Waiting }.stage)

        // The seconds go down while I watch …
        clock.now = TestNow.plusSeconds(25)
        main.scheduler.advanceTimeBy(1_001)
        // The countdown starts on the database's thread, at the end of the step that shows "Waiting": a moment after
        // the screen changes, so its first count can come after the clock moved. Hence the wait in real time.
        assertEquals(ReviewStage.Waiting(35), inRealTime { model.state.first { it.stage == ReviewStage.Waiting(35) } }.stage)
        // … and when the minute is over, the card comes by itself.
        clock.now = TestNow.plusSeconds(61)
        main.scheduler.advanceTimeBy(1_001)
        val back = inRealTime { model.state.first { it.stage is ReviewStage.Studying } }
        assertEquals(1, back.learningLeft)
    }

    @Test
    fun `I can leave the waiting screen and come back later, when the card is shown at once`() = countdownTest {
        val main = UnconfinedTestDispatcher()
        Dispatchers.setMain(main)
        val clock = MovingClock(TestNow)
        val studying = StudyRepository(db, clock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        for (card in db.cardDao().inDecks(listOf(lessonDeck)).drop(1)) study.setSuspended(card.id, true)
        val model = review(lessonDeck, studying, clock)
        model.awaitCard("I am")
        model.showAnswer()
        model.answer(Rating.Again)
        model.state.first { it.stage is ReviewStage.Waiting }

        model.setVisible(false) // I switched to another app: nothing runs, nothing plays
        val spokenBefore = voice.spoken.size
        clock.now = TestNow.plusSeconds(600)
        main.scheduler.advanceTimeBy(600_000)
        assertTrue(model.state.value.stage is ReviewStage.Waiting)
        assertEquals(spokenBefore, voice.spoken.size)

        model.setVisible(true) // back: the card is due, so it is there at once
        inRealTime { model.state.first { it.stage is ReviewStage.Studying } }
    }

    @Test
    fun `the lesson introduction offers its text, its counts and its play buttons`() = runTest {
        val model = models.track(DeckIntroViewModel(decks, study, player, voice, SavedStateHandle(mapOf("deckId" to lessonDeck))))
        val state = model.state.first { it.intro != null && it.voice != null && it.counts.total > 0 }
        assertEquals("01 être & avoir (présent)", state.deckTitle)
        assertEquals(15, state.counts.newCards)
        assertEquals(58, state.counts.total)
        assertTrue(state.intro!!.html.contains("être and avoir in the present tense"))

        model.play(PlayTap(state.intro.playItems.first(), slow = true))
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
