package io.github.hamidbahreini.remember.settings

import io.github.hamidbahreini.remember.data.entities.AiFeature
import java.time.Instant

/** How much a model thinks before it answers (SPEC §6.1). More thinking: slower, dearer, often more accurate. */
enum class ThinkingLevel(val code: String) {
    Low("low"),
    Medium("medium"),
    High("high"),
    ;

    companion object {
        fun of(code: String?): ThinkingLevel? = entries.firstOrNull { it.code == code }
    }
}

/** The first [model]'s daily limit is used up until [until] (SPEC §6.1). */
data class DailyLimitMark(val model: String, val until: Instant)

/** The model and thinking level of one AI feature, set in Settings → AI. Gemini is the only provider for now. */
data class AiFeatureSettings(val model: String, val thinking: ThinkingLevel) {
    companion object {
        /** Gemini's newest stable Flash model (checked 2026-12-07). */
        const val DefaultModel = "gemini-3.8-flash"

        /**
         * The second model (SPEC §6.1): on the free tier, stable with no shutdown date, and thinking from minimal to
         * high (Google's docs, checked 2026-12-07). In the 3.9 tests it answered in 1–2 s while gemini-3.8-flash was
         * overloaded.
         */
        const val DefaultSecondModel = "gemini-3.5-flash-lite"

        /** The monthly budget for Gemini, in US dollars (the owner's choice in Phase 0). */
        const val DefaultMonthlyBudgetUsd = 10

        /**
         * Low thinking for chat (quick and cheap); medium for "Is my sentence correct?", where accuracy matters more
         * (the owner's choice, 2026-12-07).
         */
        fun defaultFor(feature: AiFeature): AiFeatureSettings = when (feature) {
            AiFeature.CheckSentence -> AiFeatureSettings(DefaultModel, ThinkingLevel.Medium)
            AiFeature.AskAi, AiFeature.ThreadSummary, AiFeature.TestConnection -> AiFeatureSettings(DefaultModel, ThinkingLevel.Low)
        }

        /** The features that have their own line in Settings → AI. */
        val Adjustable = listOf(AiFeature.AskAi, AiFeature.CheckSentence)
    }
}
