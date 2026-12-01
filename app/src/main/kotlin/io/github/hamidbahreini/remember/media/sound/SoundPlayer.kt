package io.github.hamidbahreini.remember.media.sound

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Plays audio files: my recordings and imported sounds (SPEC §5.5). */
interface SoundPlayer {
    /**
     * Plays [file] and returns when it has finished or was stopped.
     * @param speed 1.0 is normal; the 🐢 button plays at 0.6. The pitch stays the same.
     * @return false if the file could not be played
     */
    suspend fun play(file: File, speed: Float = 1f): Boolean

    fun stop()
}

/** [SoundPlayer] with Android's MediaPlayer. Its log tag `RememberSound` shows every file played and how long it took. */
@Singleton
class AndroidSoundPlayer @Inject constructor() : SoundPlayer {
    private var player: MediaPlayer? = null

    override suspend fun play(file: File, speed: Float): Boolean = withContext(Dispatchers.Main) {
        stop()
        if (!file.isFile) return@withContext false.also { Log.w(Tag, "missing file ${file.name}") }
        val started = SystemClock.elapsedRealtime()
        val done = suspendCancellableCoroutine { continuation ->
            val mediaPlayer = MediaPlayer()
            player = mediaPlayer
            fun finish(result: Boolean) {
                if (player === mediaPlayer) player = null
                mediaPlayer.release()
                if (continuation.isActive) continuation.resume(result)
            }
            continuation.invokeOnCancellation { if (player === mediaPlayer) stop() }
            try {
                mediaPlayer.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                mediaPlayer.setDataSource(file.path)
                mediaPlayer.setOnCompletionListener { finish(true) }
                mediaPlayer.setOnErrorListener { _, what, extra -> Log.w(Tag, "error $what/$extra in ${file.name}"); finish(false); true }
                mediaPlayer.prepare()
                // Setting a speed on a prepared player also starts it.
                mediaPlayer.playbackParams = mediaPlayer.playbackParams.setSpeed(speed).setPitch(1f)
                if (!mediaPlayer.isPlaying) mediaPlayer.start()
            } catch (e: IOException) {
                Log.w(Tag, "can't play ${file.name}: ${e.message}")
                finish(false)
            } catch (e: IllegalStateException) {
                Log.w(Tag, "can't play ${file.name}: ${e.message}")
                finish(false)
            }
        }
        Log.i(Tag, "played ${file.name} at ${speed}x: ${if (done) "done" else "failed"} after ${SystemClock.elapsedRealtime() - started} ms")
        done
    }

    override fun stop() {
        val playing = player ?: return
        player = null
        try {
            playing.stop()
        } catch (_: IllegalStateException) {
            // not started yet
        }
        playing.release()
    }

    private companion object {
        const val Tag = "RememberSound"
    }
}
