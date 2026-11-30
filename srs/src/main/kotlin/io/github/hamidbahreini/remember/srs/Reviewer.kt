package io.github.hamidbahreini.remember.srs

import java.time.Duration
import java.time.Instant
import kotlin.random.Random

/**
 * One line of the review history.
 *
 * @property scheduledDays the new interval in whole days; 0 while the card is in (re)learning steps
 */
data class ReviewRecord(
    val cardId: Long,
    val rating: Rating,
    val reviewedAt: Instant,
    val stateBefore: CardState,
    val stabilityAfter: Double,
    val difficultyAfter: Double,
    val scheduledDays: Int,
)

/**
 * Everything that changes when a card is answered.
 *
 * @property before the answered card as it was; kept so the answer can be undone
 * @property after the answered card with its new schedule and counters
 * @property buriedSiblings other cards of the same note that are now hidden until tomorrow, as they were before
 * @property buriedUntil until when those siblings are hidden
 * @property becameLeech true when this answer made the card a leech (forgotten too many times)
 */
data class AnswerResult(
    val before: StudyCard,
    val after: StudyCard,
    val log: ReviewRecord,
    val buriedSiblings: List<StudyCard>,
    val buriedUntil: Instant?,
    val becameLeech: Boolean,
) {
    /** The buried siblings in their new, hidden form. */
    val siblingsAfter: List<StudyCard> get() = buriedSiblings.map { it.copy(buriedUntil = buriedUntil) }

    /** To undo this answer: store these cards again as they were, and delete [log]. */
    val restoreOnUndo: List<StudyCard> get() = listOf(before) + buriedSiblings
}

/** Applies answers to cards: new schedule, counters, sibling burying and leech detection. */
class Reviewer(
    private val scheduler: Scheduler,
    private val options: StudyOptions,
    private val calendar: StudyCalendar,
) {

    /**
     * The schedule the card would get for each rating, for the labels on the rating buttons.
     * [answer] gives exactly the same schedule for the same card and time.
     */
    fun preview(card: StudyCard, now: Instant): Map<Rating, CardSchedule> =
        Rating.entries.associateWith { rating -> scheduler.review(card.schedule, rating, now, fuzzFor(card)) }

    /**
     * Answers [card] with [rating] at [now].
     *
     * [siblings] are the other cards of the same note; with "bury siblings" on, the new and review
     * cards among them are hidden until the next study day.
     */
    fun answer(card: StudyCard, rating: Rating, now: Instant, siblings: Collection<StudyCard> = emptyList()): AnswerResult {
        val schedule = scheduler.review(card.schedule, rating, now, fuzzFor(card))

        val lapsed = card.schedule.state == CardState.Review && rating == Rating.Again
        val lapses = if (lapsed) card.lapses + 1 else card.lapses
        val becameLeech = lapsed && isLeech(lapses)

        val after = card.copy(
            schedule = schedule,
            reps = card.reps + 1,
            lapses = lapses,
            suspended = card.suspended || (becameLeech && options.leechSuspend),
        )

        val log = ReviewRecord(
            cardId = card.id,
            rating = rating,
            reviewedAt = now,
            stateBefore = card.schedule.state,
            stabilityAfter = checkNotNull(schedule.stability),
            difficultyAfter = checkNotNull(schedule.difficulty),
            scheduledDays = if (schedule.state == CardState.Review) Duration.between(now, schedule.due).toDays().toInt() else 0,
        )

        val tomorrow = calendar.nextDayStart(now)
        val toBury =
            if (!options.burySiblings) emptyList()
            else siblings.filter { it.canBeBuriedAsSiblingOf(card, tomorrow) }

        return AnswerResult(
            before = card,
            after = after,
            log = log,
            buriedSiblings = toBury,
            buriedUntil = tomorrow.takeIf { toBury.isNotEmpty() },
            becameLeech = becameLeech,
        )
    }

    /** Hides [card] until the next study day (the "bury" button). */
    fun bury(card: StudyCard, now: Instant): StudyCard = card.copy(buriedUntil = calendar.nextDayStart(now))

    /**
     * A card becomes a leech when it has been forgotten [StudyOptions.leechThreshold] times,
     * and is reported again after every further half threshold (as in Anki).
     */
    private fun isLeech(lapses: Int): Boolean {
        val threshold = options.leechThreshold
        val repeatEvery = (threshold / 2).coerceAtLeast(1)
        return lapses >= threshold && (lapses - threshold) % repeatEvery == 0
    }

    // Cards in learning steps are not buried: they have to be finished today.
    private fun StudyCard.canBeBuriedAsSiblingOf(answered: StudyCard, until: Instant): Boolean =
        id != answered.id &&
            noteId == answered.noteId &&
            !suspended &&
            (schedule.state == CardState.New || schedule.state == CardState.Review) &&
            (buriedUntil == null || buriedUntil < until)

    /** The same card at the same number of answers always gets the same fuzz, so preview and answer agree. */
    private fun fuzzFor(card: StudyCard): Random = Random(card.id * 1_000_003L + card.reps)
}
