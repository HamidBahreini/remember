package io.github.hamidbahreini.remember.ui

import io.github.hamidbahreini.remember.data.drive.DriveUploadWork
import io.github.hamidbahreini.remember.data.drive.NetworkNow
import io.github.hamidbahreini.remember.ui.screens.backup.DriveActivity
import io.github.hamidbahreini.remember.ui.screens.backup.driveActivity
import org.junit.Assert.assertEquals
import org.junit.Test

/** The line under the Drive account on the backup screen: what the upload is doing or waiting for. */
class DriveActivityTest {
    private val online = NetworkNow(connected = true)
    private val roaming = NetworkNow(connected = true, roaming = true)
    private val none = NetworkNow(connected = false)

    @Test fun nothingToSayWithoutAJob() {
        for (network in listOf(online, roaming, none)) assertEquals(DriveActivity.Idle, driveActivity(DriveUploadWork.None, network))
    }

    @Test fun aRunningJobIsUploading() {
        assertEquals(DriveActivity.Uploading, driveActivity(DriveUploadWork.Running, online))
    }

    @Test fun aWaitingJobSaysWhatItWaitsFor() {
        for (work in listOf(DriveUploadWork.Waiting, DriveUploadWork.Retrying)) {
            assertEquals(DriveActivity.WaitingForNetwork, driveActivity(work, none))
            // Mobile data abroad: the job waits for Wi-Fi (or for the phone to be home again).
            assertEquals(DriveActivity.WaitingRoaming, driveActivity(work, roaming))
        }
        // Online: a new job starts shortly; one that was cut off waits for its next try.
        assertEquals(DriveActivity.Starting, driveActivity(DriveUploadWork.Waiting, online))
        assertEquals(DriveActivity.WaitingToRetry, driveActivity(DriveUploadWork.Retrying, online))
    }
}
