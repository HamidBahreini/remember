package io.github.hamidbahreini.remember.settings

/** How a day's goal is measured. */
enum class GoalKind {
    /** All reviews due today and today's new cards are answered at least once; cards in learning steps don't count. */
    Cards,

    /** I studied for a number of minutes. */
    Minutes,
}

/**
 * My daily goal (SPEC §5.6). By default it is "finish today's cards", not a number picked out of the air.
 *
 * @property minutes the goal when [kind] is [GoalKind.Minutes]
 * @property restDay one missed day in any seven doesn't break the streak
 */
data class DailyGoal(val kind: GoalKind = GoalKind.Cards, val minutes: Int = DefaultMinutes, val restDay: Boolean = true) {
    companion object {
        const val DefaultMinutes = 20
        const val MinMinutes = 5
        const val MaxMinutes = 180
        const val StepMinutes = 5
    }
}
