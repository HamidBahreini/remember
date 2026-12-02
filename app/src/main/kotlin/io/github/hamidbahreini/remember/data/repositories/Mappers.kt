package io.github.hamidbahreini.remember.data.repositories

import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.srs.CardSchedule
import io.github.hamidbahreini.remember.srs.Fsrs6Config
import io.github.hamidbahreini.remember.srs.Fsrs6Parameters
import io.github.hamidbahreini.remember.srs.StudyCard
import io.github.hamidbahreini.remember.srs.StudyOptions

// Translations between database rows and the types of the study engine (:srs).

fun CardEntity.toStudyCard(): StudyCard = StudyCard(
    id = id,
    noteId = noteId,
    schedule = CardSchedule(state = state, step = step, stability = stability, difficulty = difficulty, due = due, lastReview = lastReview),
    reps = reps,
    lapses = lapses,
    suspended = suspended,
    buriedUntil = buriedUntil,
)

/** This row with the schedule and counters of [card]; deck, note and flag stay as they are. */
fun CardEntity.withStudy(card: StudyCard): CardEntity {
    require(card.id == id) { "Card ${card.id} can't be stored in the row of card $id" }
    return copy(
        state = card.schedule.state,
        step = card.schedule.step,
        stability = card.schedule.stability,
        difficulty = card.schedule.difficulty,
        due = card.schedule.due,
        lastReview = card.schedule.lastReview,
        reps = card.reps,
        lapses = card.lapses,
        suspended = card.suspended,
        buriedUntil = card.buriedUntil,
    )
}

/** Throws [IllegalArgumentException] if a value is not allowed. */
fun DeckConfigEntity.toStudyOptions(): StudyOptions = StudyOptions(
    newPerDay = newPerDay,
    reviewsPerDay = reviewsPerDay,
    newCardOrder = newCardOrder,
    mixSubDecks = mixSubDecks,
    burySiblings = burySiblings,
    leechThreshold = leechThreshold,
    leechSuspend = leechSuspend,
)

/** Throws [IllegalArgumentException] if a value is not allowed. */
fun DeckConfigEntity.toFsrsConfig(): Fsrs6Config = Fsrs6Config(
    parameters = fsrsParams ?: Fsrs6Parameters.Default,
    desiredRetention = desiredRetention,
    learningSteps = learningSteps,
    relearningSteps = relearningSteps,
    maximumIntervalDays = maxIntervalDays,
    enableFuzzing = fuzz,
)
