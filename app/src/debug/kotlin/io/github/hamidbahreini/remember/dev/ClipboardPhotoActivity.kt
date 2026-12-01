@file:SuppressLint("ExifInterface") // Android 13 and newer only, like the app

package io.github.hamidbahreini.remember.dev

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.media.ExifInterface
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.annotation.WorkerThread
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dev and UI test apps only: puts a test photo on the clipboard, like "Copy image" in a browser, so that
 * "Paste" in the note editor can be checked on a device without touching any other app.
 *
 * The photo is a JPEG as a phone camera writes it: stored sideways with EXIF orientation 6 (turn by 90°),
 * a GPS position, a camera make and model and a date. Once pasted, the stored picture must be upright
 * (the arrow points up) and must contain none of that information (check with
 * `adb exec-out run-as PACKAGE cat files/media/FILE | grep -c -a -e SecretCam -e GPS`: 0).
 *
 * Start: `scripts/ui.sh -t phone start io.github.hamidbahreini.remember.uitest io.github.hamidbahreini.remember.dev.ClipboardPhotoActivity`
 */
class ClipboardPhotoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val photo = File(File(cacheDir, "media-in").apply { mkdirs() }, "clipboard-test.jpg")
            withContext(Dispatchers.IO) { writePhoto(photo) }
            val uri = FileProvider.getUriForFile(this@ClipboardPhotoActivity, "$packageName.files", photo)
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newUri(contentResolver, "Test photo", uri))
            Log.i("RememberClipboard", "test photo on the clipboard: ${photo.length()} bytes, $uri")
            finish()
        }
    }

    /** 1600 × 1200 pixels; "up" is on the left of the stored pixels, so only EXIF orientation 6 shows it upright. */
    @WorkerThread
    private fun writePhoto(file: File) {
        val bitmap = createBitmap(1600, 1200)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(230, 240, 250))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 90, 160) }
            // An arrow pointing left (= up once turned).
            drawPath(Path().apply { moveTo(200f, 600f); lineTo(600f, 300f); lineTo(600f, 900f); close() }, paint)
            drawRect(600f, 520f, 1300f, 680f, paint)
            rotate(-90f, 800f, 600f)
            drawText("UP", 720f, 1080f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 30, 40); textSize = 140f })
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "48/1,51/1,30/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "2/1,17/1,40/1")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            setAttribute(ExifInterface.TAG_MAKE, "SecretCam")
            setAttribute(ExifInterface.TAG_MODEL, "Model-X1")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:11:30 10:00:00")
            saveAttributes()
        }
    }
}
