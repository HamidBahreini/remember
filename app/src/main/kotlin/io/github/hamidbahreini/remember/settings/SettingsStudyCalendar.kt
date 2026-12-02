package io.github.hamidbahreini.remember.settings

import android.util.Log
import io.github.hamidbahreini.remember.data.repositories.StudyCalendarProvider
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.io.IOException
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * My study calendar: the phone's time zone, and the hour a study day starts from Settings (4:00 by default).
 *
 * The hour is read in the background and followed from then on, so a calendar can be made at any moment
 * and nothing here ever makes a thread wait. The app's first screen waits for [awaitLoaded] before it
 * shows anything that counts cards.
 *
 * Never read a setting with `runBlocking` instead: the settings store finishes its first read on the
 * thread that asked first, which is the main thread (the theme). A main thread that waits for it waits
 * forever, and the app freezes at startup.
 */
@Singleton
class SettingsStudyCalendar internal constructor(settings: AppSettings, dispatcher: CoroutineDispatcher) : StudyCalendarProvider {
    @Inject constructor(settings: AppSettings) : this(settings, Dispatchers.Default)

    private val hour = AtomicInteger(AppSettings.DefaultDayStartHour)
    private val loaded = CompletableDeferred<Unit>()

    init {
        CoroutineScope(SupervisorJob() + dispatcher).launch {
            try {
                settings.dayStartHour.collect {
                    hour.set(it)
                    loaded.complete(Unit)
                }
            } catch (e: IOException) {
                // Settings that can't be read must not keep the app from starting: the default hour is used.
                Log.w("RememberSettings", "the day start hour could not be read", e)
                loaded.complete(Unit)
            }
        }
    }

    /** Returns once the hour from Settings has been read. */
    suspend fun awaitLoaded() = loaded.await()

    override fun calendar(): StudyCalendar = StudyCalendar(ZoneId.systemDefault(), dayStartHour = hour.get())
}
