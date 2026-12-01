package io.github.hamidbahreini.remember.media.sound

import android.content.Context
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Records my voice with the phone's microphone into a file (SPEC §5.5). The app needs the microphone permission first. */
interface VoiceRecorder {
    /** Starts recording into [file]. Throws [IOException] if the microphone can't be used. */
    fun start(file: File)

    /** Stops and returns how long the recording is in milliseconds, or null if nothing usable was recorded. */
    fun stop(): Long?

    /** Stops and throws the recording away. */
    fun cancel()
}

/**
 * [VoiceRecorder] with Android's MediaRecorder: AAC, mono, 44.1 kHz, 96 kbit/s, in an MP4 (.m4a) file.
 * No location or other metadata is written into the file.
 */
@Singleton
class AndroidVoiceRecorder @Inject constructor(@ApplicationContext private val context: Context) : VoiceRecorder {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    override fun start(file: File) {
        cancel()
        val mediaRecorder = MediaRecorder(context)
        try {
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mediaRecorder.setAudioChannels(1)
            mediaRecorder.setAudioSamplingRate(44_100)
            mediaRecorder.setAudioEncodingBitRate(96_000)
            mediaRecorder.setOutputFile(file)
            mediaRecorder.prepare()
            mediaRecorder.start()
        } catch (e: RuntimeException) {
            mediaRecorder.release()
            throw IOException("The microphone can't be used", e)
        }
        recorder = mediaRecorder
        this.file = file
        startedAt = SystemClock.elapsedRealtime()
    }

    override fun stop(): Long? {
        val mediaRecorder = recorder ?: return null
        val length = SystemClock.elapsedRealtime() - startedAt
        recorder = null
        val ok = try {
            mediaRecorder.stop()
            true
        } catch (_: RuntimeException) {
            false // stopped right after starting: nothing was recorded
        } finally {
            mediaRecorder.release()
        }
        Log.i("RememberSound", "recorded ${file?.name}: ${if (ok) "$length ms" else "nothing"}")
        if (!ok) file?.delete()
        return length.takeIf { ok }
    }

    override fun cancel() {
        if (recorder != null) stop()
        file?.delete()
        file = null
    }
}
