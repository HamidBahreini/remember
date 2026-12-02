// Android's own ExifInterface: the AndroidX copy only fixes Android versions older than this app supports (13).
@file:SuppressLint("ExifInterface")

package io.github.hamidbahreini.remember.media

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max

/** A picture ready to be stored: WebP bytes made from the pixels alone. */
class EncodedImage(val bytes: ByteArray, val width: Int, val height: Int)

/** The bytes are not a picture this phone can read. */
class NotAPictureException : IOException("Not a picture this phone can read")

/**
 * Turns a photo or a picture into what the app stores (SPEC §5.5):
 * - upright: the orientation the camera wrote into the EXIF data is applied to the pixels;
 * - at most [DefaultMaxSide] pixels on its longest side (or the size passed in);
 * - encoded as WebP from the pixels only. Nothing else of the original file is kept: no EXIF, so no GPS
 *   position, no camera model, no date; no XMP. That matters because backups go to Google Drive.
 */
object ImageImport {
    const val DefaultMaxSide = 1024
    private const val Quality = 82

    fun toWebp(original: ByteArray, maxSide: Int = DefaultMaxSide): EncodedImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(original, 0, original.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw NotAPictureException()
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(max(bounds.outWidth, bounds.outHeight), maxSide) }
        val decoded = BitmapFactory.decodeByteArray(original, 0, original.size, options) ?: throw NotAPictureException()
        val upright = transform(decoded, orientation(original), maxSide)
        val out = ByteArrayOutputStream()
        if (!upright.compress(Bitmap.CompressFormat.WEBP_LOSSY, Quality, out)) throw IOException("The picture could not be encoded")
        return EncodedImage(out.toByteArray(), upright.width, upright.height)
    }

    /**
     * How much smaller to decode: the largest power of two that keeps the longest side at [maxSide] or more.
     * A 4000-pixel photo is decoded at 2000 pixels instead of in full, which saves a lot of memory.
     */
    /** Width and height of a PNG file, read from its header; null if [bytes] is not a PNG. */
    fun pngSize(bytes: ByteArray): Pair<Int, Int>? {
        val signature = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)
        if (bytes.size < 24 || !bytes.copyOfRange(0, 8).contentEquals(signature)) return null
        fun int(at: Int) = (0 until 4).fold(0) { value, i -> (value shl 8) or (bytes[at + i].toInt() and 0xFF) }
        return int(16) to int(20)
    }

    internal fun sampleSize(longest: Int, maxSide: Int): Int {
        var sample = 1
        while (longest / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    private fun orientation(original: ByteArray): Int = try {
        ExifInterface(ByteArrayInputStream(original)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL // no EXIF data (PNG, GIF, a screenshot): already upright
    }

    /** Applies the EXIF orientation and scales the longest side down to [maxSide]. */
    private fun transform(bitmap: Bitmap, orientation: Int, maxSide: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> { matrix.setRotate(180f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        }
        val longest = max(bitmap.width, bitmap.height)
        if (longest > maxSide) matrix.postScale(maxSide.toFloat() / longest, maxSide.toFloat() / longest)
        if (matrix.isIdentity) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
