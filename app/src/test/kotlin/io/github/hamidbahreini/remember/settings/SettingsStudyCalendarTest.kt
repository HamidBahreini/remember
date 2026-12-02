package io.github.hamidbahreini.remember.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The study calendar follows the "a study day starts at" setting, and reading it never makes a thread wait. */
@RunWith(RobolectricTestRunner::class)
class SettingsStudyCalendarTest {
    private val noon = Instant.parse("2026-03-10T12:00:00Z")

    private fun settings() =
        AppSettings(PreferenceDataStoreFactory.create { File(RuntimeEnvironment.getApplication().cacheDir, "calendar-${System.nanoTime()}.preferences_pb") })

    /** When the study day of [noon] starts, for a day start at [hour]. */
    private fun dayStart(hour: Int) = StudyCalendar(ZoneId.systemDefault(), dayStartHour = hour).dayStart(noon)

    @Test
    fun `the calendar starts the day at the hour from Settings and follows a change`() = runBlocking {
        val settings = settings()
        settings.setDayStartHour(6)
        val calendar = SettingsStudyCalendar(settings, Dispatchers.Default)
        withTimeout(5_000) { calendar.awaitLoaded() }
        assertEquals(dayStart(6), calendar.calendar().dayStart(noon))

        settings.setDayStartHour(2)
        withTimeout(5_000) { while (calendar.calendar().dayStart(noon) != dayStart(2)) delay(10) }
    }

    @Test
    fun `without a stored hour the day starts at four`() = runBlocking {
        val calendar = SettingsStudyCalendar(settings(), Dispatchers.Default)
        // Usable at once, before anything was read: asking for a calendar never waits.
        assertEquals(dayStart(4), calendar.calendar().dayStart(noon))
        withTimeout(5_000) { calendar.awaitLoaded() }
        assertEquals(dayStart(4), calendar.calendar().dayStart(noon))
    }

    /**
     * The app froze at startup when a setting was read with `runBlocking` on the main thread: the settings
     * store finishes its first read on the thread that asked first, which is the main thread. So the app's
     * own code never blocks a thread to wait for a coroutine.
     */
    @Test
    fun `no code of the app waits for a coroutine by blocking its thread`() {
        val sources = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("the app's sources were not found from ${File(".").absolutePath}", sources.size > 50)
        val blocking = sources.filter { file ->
            file.readLines().any { line -> !line.trimStart().startsWith("*") && !line.trimStart().startsWith("//") && "runBlocking" in line }
        }
        assertEquals(emptyList<String>(), blocking.map { it.name })
    }
}
