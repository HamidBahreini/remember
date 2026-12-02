package io.github.hamidbahreini.remember.data.repositories

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.hamidbahreini.remember.media.MediaLibrary
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The pictures that come with the built-in lessons. They are in the app's assets; a lesson's notes can
 * only show files of my media folder, so a picture is copied there when its lesson is added.
 */
fun interface LessonMedia {
    /** Makes sure the picture at [assetPath] is in my media folder and returns its file name there. */
    suspend fun store(assetPath: String): String

    companion object {
        /** "lessons/fr-v01/maison.png" → "lesson-fr-v01-maison.png": the name the picture gets in my media folder. */
        fun fileName(assetPath: String): String = "lesson-" + assetPath.removePrefix("lessons/").replace('/', '-')

        /** For tests that are not about pictures: the name only, no file. */
        val NamesOnly = LessonMedia { fileName(it) }
    }
}

/** Copies the pictures from the app's assets into the media folder, as they are. */
@Singleton
class AssetLessonMedia @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: MediaLibrary,
) : LessonMedia {
    override suspend fun store(assetPath: String): String {
        val bytes = withContext(Dispatchers.IO) { context.assets.open(assetPath).use { it.readBytes() } }
        return library.addBuiltIn(LessonMedia.fileName(assetPath), bytes)
    }
}
