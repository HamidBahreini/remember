package io.github.hamidbahreini.remember.ui

import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.ui.screens.deckoptions.PresetField
import io.github.hamidbahreini.remember.ui.screens.deckoptions.PresetForm
import io.github.hamidbahreini.remember.ui.screens.deckoptions.StepsFormat
import io.github.hamidbahreini.remember.srs.NewCardOrder
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresetFormTest {
    private val preset = DeckConfigEntity(id = 7, name = "Français", fsrsParams = null)
    private val form = PresetForm.from(preset)

    private fun valid(form: PresetForm) = (form.toPreset(preset) as PresetForm.Result.Valid).preset
    private fun wrong(form: PresetForm) = (form.toPreset(preset) as PresetForm.Result.Invalid).fields

    @Test
    fun `a preset is shown as text and read back unchanged`() {
        assertEquals("15", form.newPerDay)
        assertEquals("90", form.retentionPercent)
        assertEquals("1m 10m", form.learningSteps)
        assertEquals("10m", form.relearningSteps)
        assertEquals(preset, valid(form))
        assertEquals("92.5", PresetForm.from(preset.copy(desiredRetention = 0.925)).retentionPercent)
    }

    @Test
    fun `changed values reach the preset, also when typed with Persian digits`() {
        val changed = valid(
            form.copy(
                name = "  Rapide ", newPerDay = "۲۰", reviewsPerDay = " 150 ", newCardOrder = NewCardOrder.Random, mixSubDecks = false,
                retentionPercent = "۸۵٫۵", learningSteps = "30s, 5m 1h", relearningSteps = "", maxIntervalDays = "365", burySiblings = false,
                leechThreshold = "4", leechSuspend = true, fuzz = false,
            ),
        )
        assertEquals("Rapide", changed.name)
        assertEquals(20, changed.newPerDay)
        assertEquals(150, changed.reviewsPerDay)
        assertEquals(NewCardOrder.Random, changed.newCardOrder)
        assertEquals(false, changed.mixSubDecks)
        assertEquals(0.855, changed.desiredRetention, 1e-12)
        assertEquals(listOf(Duration.ofSeconds(30), Duration.ofMinutes(5), Duration.ofHours(1)), changed.learningSteps)
        assertEquals(emptyList<Duration>(), changed.relearningSteps)
        assertEquals(365, changed.maxIntervalDays)
        assertEquals(false, changed.burySiblings); assertEquals(4, changed.leechThreshold); assertEquals(true, changed.leechSuspend); assertEquals(false, changed.fuzz)
        assertEquals(7, changed.id) // still the same preset
    }

    @Test
    fun `every value that is wrong is reported, not only the first`() {
        assertEquals(setOf(PresetField.NewPerDay), wrong(form.copy(newPerDay = "")))
        assertEquals(setOf(PresetField.NewPerDay), wrong(form.copy(newPerDay = "10000")))
        assertEquals(setOf(PresetField.NewPerDay), wrong(form.copy(newPerDay = "-1")))
        assertEquals(setOf(PresetField.NewPerDay), wrong(form.copy(newPerDay = "1.5")))
        assertEquals(setOf(PresetField.Retention), wrong(form.copy(retentionPercent = "69")))
        assertEquals(setOf(PresetField.Retention), wrong(form.copy(retentionPercent = "100")))
        assertEquals(setOf(PresetField.MaxInterval), wrong(form.copy(maxIntervalDays = "0")))
        assertEquals(setOf(PresetField.LeechThreshold), wrong(form.copy(leechThreshold = "100")))
        assertEquals(
            setOf(PresetField.Name, PresetField.ReviewsPerDay, PresetField.LearningSteps, PresetField.RelearningSteps),
            wrong(form.copy(name = " ", reviewsPerDay = "many", learningSteps = "1x", relearningSteps = "0m")),
        )
    }

    @Test
    fun `steps are written with a unit, minutes without one`() {
        assertEquals(listOf(Duration.ofMinutes(1), Duration.ofMinutes(10), Duration.ofDays(1)), StepsFormat.parse("1 10m 1D"))
        assertEquals(listOf(Duration.ofMinutes(10)), StepsFormat.parse("۱۰m"))
        assertEquals(emptyList<Duration>(), StepsFormat.parse("  "))
        assertNull(StepsFormat.parse("ten minutes"))
        assertNull(StepsFormat.parse("1m -5m"))
        assertEquals("90s 1m 2h 3d", StepsFormat.format(listOf(Duration.ofSeconds(90), Duration.ofSeconds(60), Duration.ofMinutes(120), Duration.ofHours(72))))
        val steps = listOf(Duration.ofSeconds(45), Duration.ofMinutes(25), Duration.ofHours(5), Duration.ofDays(2))
        assertEquals(steps, StepsFormat.parse(StepsFormat.format(steps)))
    }
}
