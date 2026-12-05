package io.github.hamidbahreini.remember.data

import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.hamidbahreini.remember.data.backup.WorkManagerBackupSchedule
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The daily backup job as WorkManager gets it (SPEC §9). */
@RunWith(RobolectricTestRunner::class)
class DailyBackupScheduleTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
    }

    private fun jobs(): List<WorkInfo> = WorkManager.getInstance(context).getWorkInfosForUniqueWork(WorkManagerBackupSchedule.WorkName).get()

    @Test
    fun `the daily job is one job a day that waits for free storage, and turning it off removes it`() {
        val schedule = WorkManagerBackupSchedule(context)
        schedule.apply(true)
        schedule.apply(true) // at every start of the app: still one job
        val job = jobs().single()
        assertEquals(WorkInfo.State.ENQUEUED, job.state)
        assertEquals(TimeUnit.DAYS.toMillis(1), job.periodicityInfo!!.repeatIntervalMillis)
        assertTrue(job.constraints.requiresStorageNotLow())

        schedule.apply(false)
        assertTrue(jobs().all { it.state == WorkInfo.State.CANCELLED })
        schedule.apply(true)
        assertEquals(1, jobs().count { it.state == WorkInfo.State.ENQUEUED })
    }
}
