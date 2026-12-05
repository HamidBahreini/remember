package io.github.hamidbahreini.remember.media

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Where the pictures and sounds of my cards are stored: the app-private folder `files/media/` (SPEC §5.5). */
@Singleton
class MediaFiles @Inject constructor(@ApplicationContext context: Context) {
    val directory: File = File(context.filesDir, FolderName)

    /**
     * Files on their way in: a photo the camera app writes, a recording in progress. They are deleted once
     * they are stored in [directory]. In the cache, so Android may also clear them. Shared with the camera app
     * through the FileProvider (`res/xml/file_paths.xml`).
     */
    val incoming: File = File(context.cacheDir, "media-in")

    companion object {
        /** The name of the media folder inside the app's files. */
        const val FolderName = "media"
    }
}
