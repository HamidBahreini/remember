package io.github.hamidbahreini.remember.screenshots

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.hamidbahreini.remember.settings.AppLanguage
import io.github.hamidbahreini.remember.ui.theme.RememberTheme
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** One way a screen is captured: a language and a light or dark theme. */
data class ScreenshotVariant(val language: AppLanguage, val dark: Boolean) {
    /** Robolectric qualifiers, added on top of the device set by the test class. */
    val qualifiers: String get() = "+${language.tag}-${if (dark) "night" else "notnight"}"

    /** Used in the test name and in the image file name, e.g. "fa_dark". */
    override fun toString(): String = "${language.tag}_${if (dark) "dark" else "light"}"

    companion object {
        /** Every screen is captured in fa and en × light and dark (CLAUDE.md, Definition of done). */
        val all: List<ScreenshotVariant> =
            AppLanguage.entries.flatMap { language ->
                listOf(false, true).map { dark -> ScreenshotVariant(language, dark) }
            }
    }
}

/**
 * Renders [content] inside the app theme for [variant] and saves it as
 * `src/test/screenshots/<name>_<variant>.png`.
 *
 * Images are written by `./gradlew recordRoborazziDebug` and compared by `./gradlew verifyRoborazziDebug`.
 */
fun captureScreen(name: String, variant: ScreenshotVariant, content: @Composable () -> Unit) {
    RuntimeEnvironment.setQualifiers(variant.qualifiers)
    captureRoboImage(filePath = "src/test/screenshots/${name}_$variant.png") {
        RememberTheme { content() }
    }
}

/**
 * Like [captureScreen], for a screen with an animation that never ends (a progress bar that runs until the work is
 * done): [captureScreen] would wait forever for the screen to settle. Compose's test runner stops such animations,
 * and the whole screen is captured, dialogs included.
 */
@OptIn(ExperimentalTestApi::class)
fun captureBusyScreen(name: String, variant: ScreenshotVariant, content: @Composable () -> Unit) {
    RuntimeEnvironment.setQualifiers(variant.qualifiers)
    val app = RuntimeEnvironment.getApplication()
    // The screen is shown in a plain activity, which the app's manifest doesn't list.
    shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    runComposeUiTest {
        setContent { RememberTheme { content() } }
        waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_$variant.png")
    }
}
