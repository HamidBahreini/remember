package io.github.hamidbahreini.remember.screenshots

import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.hamidbahreini.remember.data.db.DatabaseStartup
import io.github.hamidbahreini.remember.ui.screens.startup.DatabaseProblemScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class DatabaseProblemScreenshotTest(private val variant: ScreenshotVariant) {

    @Test
    fun safetyCopyFailed() {
        captureScreen("database_problem", variant) {
            DatabaseProblemScreen(
                problem = DatabaseStartup.SafetyCopyFailed(
                    neededBytes = 48_500_000,
                    freeBytes = 3_200_000,
                    detail = "write failed: ENOSPC (No space left on device)",
                ),
                onRetry = {},
            )
        }
    }

    @Test
    fun restoreFailed() {
        captureScreen("database_problem_restore", variant) {
            DatabaseProblemScreen(problem = DatabaseStartup.RestoreFailed("Could not move media into place"), onRetry = {})
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
