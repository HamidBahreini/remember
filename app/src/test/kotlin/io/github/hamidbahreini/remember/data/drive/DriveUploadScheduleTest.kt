package io.github.hamidbahreini.remember.data.drive

import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The upload job as WorkManager gets it (SPEC §9.1): one at a time, on any connection but mobile data while roaming. */
@RunWith(RobolectricTestRunner::class)
class DriveUploadScheduleTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
    }

    private fun jobs(): List<WorkInfo> = WorkManager.getInstance(context).getWorkInfosForUniqueWork(WorkManagerDriveUploadSchedule.WorkName).get()
    private fun waiting(): WorkInfo = jobs().single { it.state == WorkInfo.State.ENQUEUED }

    @Test
    fun `one upload waits for a connection that is not roaming, Wi-Fi or mobile data`() = runBlocking {
        val schedule = WorkManagerDriveUploadSchedule(context)
        assertEquals(DriveUploadWork.None, schedule.work.first())

        schedule.request(now = false)
        val first = waiting()
        assertEquals(NetworkType.NOT_ROAMING, first.constraints.requiredNetworkType)
        assertNull(first.constraints.requiredNetworkRequest)
        assertEquals(DriveUploadWork.Waiting, schedule.work.first())

        // After a daily backup or at start: the waiting one is enough.
        schedule.request(now = false)
        assertEquals(first.id, waiting().id)

        // "Back up to Drive now" or a new connection: a fresh job that starts as soon as it can.
        schedule.request(now = true)
        val second = waiting()
        assertNotEquals(first.id, second.id)
        assertEquals(NetworkType.NOT_ROAMING, second.constraints.requiredNetworkType)
        assertEquals(1, jobs().count { it.state == WorkInfo.State.ENQUEUED })

        // Disconnecting Drive: nothing left to run.
        schedule.cancel()
        assertTrue(jobs().none { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING })
        assertEquals(DriveUploadWork.None, schedule.work.first())
    }
}
