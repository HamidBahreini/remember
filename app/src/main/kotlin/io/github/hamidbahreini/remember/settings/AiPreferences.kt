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
        /**
         * The owner's choice after the model comparison of 2026-12-08 (task 3.16): on the free tier it was the only
         * model that answered reliably (25 of 33 tries, its first text after a median 2.7 s), and it was as accurate
         * as gemini-3.8-flash and gemini-4-hydrogen, which Google refused nearly every time. Stable, on the free tier,
         * no shutdown date, thinking from minimal to high (Google's docs, checked 2026-12-08).
         */
        const val DefaultModel = "gemini-3.5-flash-lite"

        /**
         * No second model by default (the owner's choice, 2026-12-08): with one, the first model gets a single try,
         * and the models that could take over were busier than the first. Without one, it gets its usual retries.
         */
        const val DefaultSecondModel = ""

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
