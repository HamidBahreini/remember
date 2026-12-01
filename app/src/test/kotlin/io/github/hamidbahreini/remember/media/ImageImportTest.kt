package io.github.hamidbahreini.remember.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Pictures are stored upright, smaller, as WebP, and without location or any other metadata (SPEC §5.5). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageImportTest {
    @get:Rule val folder = TemporaryFolder()

    /** A landscape photo, red in its top-left quarter, as a camera would save it: JPEG with EXIF. */
    private fun cameraPhoto(width: Int = 1600, height: Int = 1200, orientation: Int = ExifInterface.ORIENTATION_ROTATE_90): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.BLUE)
            drawRect(0f, 0f, width / 2f, height / 2f, Paint().apply { color = Color.RED })
        }
        val file = folder.newFile("photo.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "48/1,51/1,30/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "2/1,17/1,40/1")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            setAttribute(ExifInterface.TAG_MAKE, "SecretCam")
            setAttribute(ExifInterface.TAG_MODEL, "Model-X1")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:11:30 10:00:00")
            saveAttributes()
        }
        return file.readBytes()
    }

    /** The chunks of a WebP (RIFF) file: "VP8 ", "VP8L", "VP8X", "EXIF", "XMP ", … */
    private fun webpChunks(bytes: ByteArray): List<String> {
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WEBP", String(bytes, 8, 4, Charsets.US_ASCII))
        val chunks = mutableListOf<String>()
        var at = 12
        while (at + 8 <= bytes.size) {
            chunks += String(bytes, at, 4, Charsets.US_ASCII)
            val size = (bytes[at + 4].toInt() and 0xff) or ((bytes[at + 5].toInt() and 0xff) shl 8) or
                ((bytes[at + 6].toInt() and 0xff) shl 16) or ((bytes[at + 7].toInt() and 0xff) shl 24)
            at += 8 + size + (size and 1)
        }
        return chunks
    }

    @Test
    fun `the photo source really has a GPS position and a camera name`() {
        val photo = folder.newFile("check.jpg").apply { writeBytes(cameraPhoto()) }
        val exif = ExifInterface(photo.path)
        assertTrue(exif.getLatLong(FloatArray(2)))
        assertEquals("SecretCam", exif.getAttribute(ExifInterface.TAG_MAKE))
    }

    @Test
    fun `a camera photo is stored as WebP without EXIF, GPS or camera details`() {
        val image = ImageImport.toWebp(cameraPhoto())
        val chunks = webpChunks(image.bytes)
        assertFalse("chunks: $chunks", chunks.any { it == "EXIF" || it == "XMP " })
        val text = String(image.bytes, Charsets.ISO_8859_1)
        for (secret in listOf("SecretCam", "Model-X1", "2026:11:30", "GPS")) assertFalse(secret, secret in text)

        val stored = folder.newFile("stored.webp").apply { writeBytes(image.bytes) }
        val exif = ExifInterface(stored.path)
        assertFalse(exif.getLatLong(FloatArray(2)))
        assertEquals(null, exif.getAttribute(ExifInterface.TAG_MAKE))
    }

    @Test
    fun `the photo is turned upright and its longest side is at most 1024 pixels`() {
        val image = ImageImport.toWebp(cameraPhoto())
        // 1600 × 1200, turned by 90°: 1200 × 1600, then made smaller: 768 × 1024.
        assertEquals(768, image.width)
        assertEquals(1024, image.height)
        val bitmap = BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size)
        assertEquals(768, bitmap.width)
        // The red top-left quarter is now the top-right quarter.
        val topRight = bitmap.getPixel(bitmap.width * 3 / 4, bitmap.height / 4)
        val topLeft = bitmap.getPixel(bitmap.width / 4, bitmap.height / 4)
        assertTrue("top right should be red: ${Integer.toHexString(topRight)}", Color.red(topRight) > 200 && Color.blue(topRight) < 60)
        assertTrue("top left should be blue: ${Integer.toHexString(topLeft)}", Color.blue(topLeft) > 200 && Color.red(topLeft) < 60)
    }

    @Test
    fun `a small picture keeps its size, and a transparent one stays transparent`() {
        val bitmap = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawRect(0f, 0f, 150f, 200f, Paint().apply { color = Color.GREEN })
        val png = File(folder.root, "copied.png").apply { outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }.readBytes()

        val image = ImageImport.toWebp(png)
        assertEquals(300 to 200, image.width to image.height)
        val stored = BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size)
        assertEquals(0, Color.alpha(stored.getPixel(250, 100)))
        assertTrue(Color.green(stored.getPixel(50, 100)) > 200)
    }

    @Test(expected = NotAPictureException::class)
    fun `something that is not a picture is refused`() {
        ImageImport.toWebp("<html>not a picture</html>".toByteArray())
    }

    @Test
    fun `big photos are decoded smaller to save memory`() {
        assertEquals(1, ImageImport.sampleSize(1024, 1024))
        assertEquals(1, ImageImport.sampleSize(2047, 1024))
        assertEquals(2, ImageImport.sampleSize(2048, 1024))
        assertEquals(2, ImageImport.sampleSize(4000, 1024)) // a quarter would be 1000 pixels: too small
        assertEquals(4, ImageImport.sampleSize(4096, 1024))
    }
}
