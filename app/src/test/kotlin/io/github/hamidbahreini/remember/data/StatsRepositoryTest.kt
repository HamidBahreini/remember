package io.github.hamidbahreini.remember.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.StatsRepository
import io.github.hamidbahreini.remember.data.repositories.StudyCalendarProvider
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.stats.Retention
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DailyGoal
import io.github.hamidbahreini.remember.settings.GoalKind
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The daily goal, the streak and the statistics, with a real database. */
@RunWith(RobolectricTestRunner::class)
class StatsRepositoryTest {
    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var study: StudyRepository
    private lateinit var settings: AppSettings
    private lateinit var stats: StatsRepository
    private val calendars = StudyCalendarProvider { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
    private val today: LocalDate = LocalDate.parse("2026-03-10")
    private var french = 0L
    private var english = 0L

    @Before fun open() = runBlocking {
        settings = AppSettings(PreferenceDataStoreFactory.create { File(RuntimeEnvironment.getApplication().cacheDir, "stats-${System.nanoTime()}.preferences_pb") })
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        study = StudyRepository(db, TestClock, calendars)
        stats = StatsRepository(db, study, settings, calendars, TestClock)
        notes.ensureBuiltInNoteTypes()
        french = db.deckDao().byName("Français")!!.id
        english = db.deckDao().byName("English")!!.id
    }

    @After fun close() = db.close()

    private suspend fun basic(deck: Long, front: String): Long {
        val type = notes.noteTypes().first { it.builtInKey == "basic" }.id
        return db.cardDao().ofNote(notes.addNote(type, deck, mapOf("Front" to front, "Back" to "b"))).single().id
    }

    private suspend fun log(cardId: Long?, daysAgo: Long, rating: Rating = Rating.Good, before: CardState = CardState.Review, seconds: Int = 6) {
        db.reviewLogDao().insert(
            ReviewLogEntity(cardId = cardId, rating = rating, reviewedAt = TestNow.minus(Duration.ofDays(daysAgo)), durationMs = seconds * 1000L, stateBefore = before, stabilityAfter = 5.0, difficultyAfter = 5.0, scheduledDays = 3),
        )
    }

    @Test
    fun `today's cards - the goal is met when I studied and nothing waits, and the day stays a goal day`() = runTest {
        val first = basic(english, "one")
        val second = basic(english, "two")
        var status = stats.goalStatus()
        assertFalse(status.met)
        assertEquals(2, status.cardsLeft)
        assertEquals(0, status.streak)

        study.answer(first, Rating.Easy, 4_000) // "Easy" learns a card at once
        status = stats.goalStatus()
        assertFalse(status.met)
        assertEquals(1, status.cardsLeft)
        assertEquals(1, status.answersToday)

        study.answer(second, Rating.Easy, 6_000)
        status = stats.goalStatus()
        assertTrue(status.met)
        assertEquals(0, status.cardsLeft)
        assertEquals(10_000, status.millisToday)
        assertEquals(1, status.streak)
        assertEquals(setOf(today), settings.goalMetDays.first())

        // New cards added later don't take today's goal away.
        basic(english, "three")
        status = stats.goalStatus()
        assertTrue(status.met)
        assertEquals(1, status.cardsLeft)
    }

    @Test
    fun `cards in their short learning steps don't hold back today's goal`() = runTest {
        val easy = basic(english, "one")
        val hard = basic(english, "two")
        val again = basic(english, "three")
        study.answer(easy, Rating.Easy, 4_000)
        study.answer(hard, Rating.Hard, 4_000) // back in a few minutes
        var status = stats.goalStatus()
        assertFalse("one new card has not been seen yet", status.met)
        assertEquals(1, status.cardsLeft)

        study.answer(again, Rating.Again, 4_000) // back in a minute
        status = stats.goalStatus()
        assertTrue("every new card was answered once; two are still in their learning steps", status.met)
        assertEquals(0, status.cardsLeft)
        assertEquals(2, study.deckCounts().getValue(english).learning)
        assertEquals(1, status.streak)

        // A review due today counts until it is answered once, also if it is forgotten ("Again" → relearning).
        val review = db.cardDao().byId(basic(english, "four"))!!
        db.cardDao().update(review.copy(state = CardState.Review, step = null, due = TestNow.minus(Duration.ofDays(1)), stability = 3.0, difficulty = 5.0, lastReview = TestNow.minus(Duration.ofDays(4)), reps = 2))
        assertEquals(1, stats.goalStatus().cardsLeft)
        study.answer(review.id, Rating.Again, 4_000)
        assertEquals(0, stats.goalStatus().cardsLeft)
    }

    @Test
    fun `nothing to do is not a goal day, and a minutes goal counts study time`() = runTest {
        assertFalse(stats.goalStatus().met) // no cards at all, nothing studied

        settings.setDailyGoal(DailyGoal(kind = GoalKind.Minutes, minutes = 5, restDay = true))
        val card = basic(english, "one")
        log(card, daysAgo = 0, seconds = 200)
        assertFalse(stats.goalStatus().met)
        log(card, daysAgo = 0, seconds = 100)
        val status = stats.goalStatus()
        assertTrue(status.met)
        assertEquals(GoalKind.Minutes, status.goal.kind)

        // Yesterday and the day before were goal days, the day before that not, then two more: the rest day keeps the streak.
        for (back in listOf(1L, 2L, 4L, 5L)) settings.markGoalMet(today.minusDays(back))
        assertEquals(5, stats.goalStatus().streak)
        settings.setDailyGoal(DailyGoal(kind = GoalKind.Minutes, minutes = 5, restDay = false))
        assertEquals(3, stats.goalStatus().streak)
    }

    @Test
    fun `the summary gives study time, retention per deck, the forecast and the cards, also for one language`() = runTest {
        val frenchCard = basic(french, "un")
        val englishCard = basic(english, "one")
        val grammar = db.deckDao().insert(db.deckDao().byId(french)!!.copy(id = 0, name = "Français::Grammaire"))
        val grammarCard = basic(grammar, "deux")
        // A learned card that is due in two days.
        db.cardDao().update(db.cardDao().byId(grammarCard)!!.copy(state = CardState.Review, due = TestNow.plus(Duration.ofDays(2)), stability = 3.0, difficulty = 5.0))

        log(frenchCard, daysAgo = 1)
        log(frenchCard, daysAgo = 1, rating = Rating.Again)
        log(grammarCard, daysAgo = 2)
        log(grammarCard, daysAgo = 3, before = CardState.New) // learning it: no retention data
        log(englishCard, daysAgo = 0, rating = Rating.Again, seconds = 12)
        log(null, daysAgo = 5) // a card that was deleted since
        log(frenchCard, daysAgo = 40) // too old for the 30 days

        val all = stats.summary()
        assertEquals(listOf(DeckLanguage.French, DeckLanguage.English), all.languages)
        assertEquals(Retention(reviews = 5, remembered = 3), all.retention)
        assertEquals(6, all.days.sumOf { it.answers }) // the last 14 days
        assertEquals(7.0, all.secondsPerAnswer!!, 0.001)
        assertEquals(
            listOf("English" to Retention(1, 0), "Français" to Retention(3, 2), "Grammaire" to Retention(1, 1)),
            all.retentionByDeck.map { it.title to it.retention },
        )
        assertEquals(listOf(0, 0, 1), all.retentionByDeck.map { it.depth })
        assertEquals(Triple(2, 0, 1), Triple(all.cards.new, all.cards.learning, all.cards.review))

        val onlyFrench = stats.summary(DeckLanguage.French)
        assertEquals(Retention(reviews = 3, remembered = 2), onlyFrench.retention)
        assertEquals(1, onlyFrench.cards.new)
        assertEquals(14, onlyFrench.forecast.size)
        assertEquals(today, onlyFrench.forecast.first().date)
        // Today: the one new French card. In two days: the learned card, and the new one comes back around then.
        assertEquals(1, onlyFrench.forecast[0].newCards)
        assertEquals(0, onlyFrench.forecast[1].newCards)
        assertTrue(onlyFrench.forecast[2].reviews >= 1)
        assertNull(onlyFrench.heavyDay) // a few cards are far from 30 minutes
    }

    @Test
    fun `a day with more than thirty minutes of work is pointed out when new cards are part of it`() = runTest {
        val type = notes.noteTypes().first { it.builtInKey == "basic" }.id
        repeat(40) { notes.addNote(type, french, mapOf("Front" to "mot $it", "Back" to "b")) }
        // 15 new cards a day at the default pace are well under 30 minutes …
        assertNull(stats.summary().heavyDay)
        // … but not with 300 reviews waiting on top.
        val card = db.cardDao().inDecks(listOf(french)).first()
        repeat(300) { db.cardDao().insert(card.copy(id = 0, noteId = card.noteId, ord = 10 + it, state = CardState.Review, due = TestNow.plus(Duration.ofDays(1)), stability = 3.0, difficulty = 5.0)) }
        val heavy = stats.summary().heavyDay!!
        assertEquals(today.plusDays(1), heavy.date)
        assertTrue(heavy.minutes > 30)
    }
}
