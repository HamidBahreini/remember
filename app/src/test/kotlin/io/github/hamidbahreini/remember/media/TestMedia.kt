package io.github.hamidbahreini.remember.media

import io.github.hamidbahreini.remember.media.sound.SoundPlayer
import io.github.hamidbahreini.remember.media.sound.VoiceRecorder
import java.io.File

/** Plays nothing; remembers which files it was asked to play, and how fast. */
class RecordingSoundPlayer : SoundPlayer {
    val played = mutableListOf<Pair<String, Float>>()

    override suspend fun play(file: File, speed: Float): Boolean {
        played += file.name to speed
        return file.isFile
    }

    override fun stop() = Unit
}

/** "Records" by writing [content] into the file; [nextLength] null means nothing usable was recorded. */
class FakeVoiceRecorder(var content: ByteArray = "fake m4a".toByteArray()) : VoiceRecorder {
    var file: File? = null
    var nextLength: Long? = 1_500

    override fun start(file: File) {
        this.file = file
        file.writeBytes(content)
    }

    override fun stop(): Long? {
        file = null
        return nextLength
    }

    override fun cancel() {
        file?.delete()
        file = null
    }
}
