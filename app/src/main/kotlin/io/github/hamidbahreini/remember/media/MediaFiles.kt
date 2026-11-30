package io.github.hamidbahreini.remember.media

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Where the pictures and sounds of my cards are stored: the app-private folder `files/media/` (SPEC §5.5). */
@Singleton
class MediaFiles @Inject constructor(@ApplicationContext context: Context) {
    val directory: File = File(context.filesDir, "media")
}
