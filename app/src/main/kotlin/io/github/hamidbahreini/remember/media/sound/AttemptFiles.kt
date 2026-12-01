package io.github.hamidbahreini.remember.media.sound

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * My spoken attempts for "Record and compare" while studying (SPEC §5.3): one temporary file per card, only the
 * latest attempt, deleted when the study session ends. They live in the cache folder, so they are never part of a
 * note, of the media folder or of a backup.
 */
@Singleton
class AttemptFiles @Inject constructor(@ApplicationContext context: Context) {
    private val directory = File(context.cacheDir, "attempts")

    /** Where the latest attempt for [cardId] is (it may not exist). */
    fun of(cardId: Long): File = File(directory, "attempt-$cardId.m4a")

    /** Where a new attempt is recorded, before it replaces the last one. */
    fun recording(cardId: Long): File {
        directory.mkdirs()
        return File(directory, "attempt-$cardId.new.m4a")
    }

    /** The end of a session: every attempt is deleted. */
    fun clear() {
        directory.deleteRecursively()
    }
}
