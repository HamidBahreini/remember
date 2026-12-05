package io.github.hamidbahreini.remember

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** Starts the app anew, in a new process: after a restore is staged, so the database opens from the restored file. */
object AppRestart {
    fun restart(context: Context) {
        context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
        Runtime.getRuntime().exit(0)
    }
}
