package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.settings.AiFeatureSettings
import io.github.hamidbahreini.remember.settings.AppSettings

/** The first model the AI tests ask. */
const val FirstTestModel = "gemini-3.8-flash"

/** The second model the AI tests ask when the first gives way. */
const val SecondTestModel = "gemini-3.5-flash-lite"

/**
 * Sets every feature to [FirstTestModel] (with its default thinking level) and the second model to [SecondTestModel],
 * so that the tests of switching models don't depend on the defaults, which have no second model since 2026-12-08.
 */
suspend fun AppSettings.useTwoModels() {
    for (feature in AiFeature.entries) {
        setAiFeature(feature, AiFeatureSettings(FirstTestModel, AiFeatureSettings.defaultFor(feature).thinking))
    }
    setAiSecondModel(SecondTestModel)
}
