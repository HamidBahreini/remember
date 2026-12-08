package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.ai.MonthUsage
import io.github.hamidbahreini.remember.ai.UsageLine
import io.github.hamidbahreini.remember.data.entities.AiFeature
import java.time.LocalDate

/** A month of AI use for the screenshots of Settings → AI and its Usage screen (made-up numbers that add up). */
internal object SampleUsage {
    private val december: LocalDate = LocalDate.parse("2026-12-01")

    /** On the paid tier: $12.40, with a model the price table doesn't know. */
    val paid = MonthUsage(
        since = december,
        total = UsageLine(calls = 164, failed = 9, tokensIn = 1_843_210, tokensOut = 2_861_442, costMicroUsd = 12_400_000),
        byFeature = listOf(
            AiFeature.AskAi to UsageLine(118, 7, 1_502_300, 2_101_900, 9_031_000),
            AiFeature.CheckSentence to UsageLine(41, 1, 340_000, 759_000, 3_368_000),
            AiFeature.TestConnection to UsageLine(5, 1, 910, 542, 1_000),
        ),
        byModel = listOf(
            "gemini-3.8-flash" to UsageLine(120, 8, 1_603_000, 2_401_000, 11_234_000),
            "gemini-3.5-flash-lite" to UsageLine(40, 1, 220_000, 440_000, 1_166_000),
            "gemini-4-hydrogen" to UsageLine(4, 0, 20_210, 20_442, 0),
        ),
        paidMicroUsd = 12_400_000,
        unpriced = listOf("gemini-4-hydrogen"),
    )

    /** On the free tier: nothing charged, $0.42 at paid-tier prices. */
    val free = MonthUsage(
        since = december,
        total = UsageLine(calls = 23, failed = 4, tokensIn = 41_200, tokensOut = 88_900, costMicroUsd = 420_000),
        byFeature = listOf(
            AiFeature.AskAi to UsageLine(17, 3, 30_000, 70_000, 330_000),
            AiFeature.CheckSentence to UsageLine(5, 0, 11_000, 18_800, 89_000),
            AiFeature.TestConnection to UsageLine(1, 1, 200, 100, 1_000),
        ),
        byModel = listOf(
            "gemini-3.8-flash" to UsageLine(15, 4, 25_000, 60_000, 270_000),
            "gemini-3.5-flash-lite" to UsageLine(8, 0, 16_200, 28_900, 150_000),
        ),
        paidMicroUsd = 0,
        unpriced = emptyList(),
    )

    val none = MonthUsage(december, UsageLine(), emptyList(), emptyList(), paidMicroUsd = 0, unpriced = emptyList())
}
