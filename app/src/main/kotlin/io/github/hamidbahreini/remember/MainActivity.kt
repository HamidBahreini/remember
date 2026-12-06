package io.github.hamidbahreini.remember

import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.SettingsStudyCalendar
import io.github.hamidbahreini.remember.settings.ThemeChoice
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.hamidbahreini.remember.data.backup.RestoreFinisher
import io.github.hamidbahreini.remember.data.backup.AutomaticBackups
import io.github.hamidbahreini.remember.data.drive.DriveConnection
import io.github.hamidbahreini.remember.data.db.DatabaseGate
import io.github.hamidbahreini.remember.ui.screens.backup.RestoreReportDialog
import io.github.hamidbahreini.remember.data.db.DatabaseStartup
import io.github.hamidbahreini.remember.data.repositories.LessonInstaller
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.settings.AppLanguageManager
import io.github.hamidbahreini.remember.ui.navigation.RememberNavHost
import io.github.hamidbahreini.remember.ui.screens.startup.DatabaseProblemScreen
import io.github.hamidbahreini.remember.ui.theme.RememberTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The app's only Activity. Every screen is a Compose destination inside [RememberNavHost]. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var languageManager: AppLanguageManager

    @Inject
    lateinit var databaseGate: DatabaseGate

    @Inject
    lateinit var lessonInstaller: dagger.Lazy<LessonInstaller>

    // Lazy, like the lessons: it opens the database, which only the gate may allow.
    @Inject
    lateinit var restoreFinisher: dagger.Lazy<RestoreFinisher>

    @Inject
    lateinit var automaticBackups: dagger.Lazy<AutomaticBackups>

    @Inject
    lateinit var driveConnection: dagger.Lazy<DriveConnection>

    @Inject
    lateinit var mediaFiles: MediaFiles

    @Inject
    lateinit var settings: AppSettings

    @Inject
    lateinit var studyCalendar: SettingsStudyCalendar

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        // Hilt has not injected languageManager yet at this point, so a manager is created directly.
        AppLanguageManager(newBase).overrideFor(newBase)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // Light or dark: as the phone says, or as chosen in Settings. The system bars follow.
            val choice by settings.theme.collectAsStateWithLifecycle(initialValue = ThemeChoice.System)
            val dark = when (choice) {
                ThemeChoice.System -> isSystemInDarkTheme()
                ThemeChoice.Light -> false
                ThemeChoice.Dark -> true
            }
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            RememberTheme(darkTheme = dark) {
                // The screens use the database, so they only appear once the gate allows opening it.
                var attempt by remember { mutableIntStateOf(0) }
                val startup by produceState<DatabaseStartup?>(initialValue = null, attempt) {
                    val prepared = withContext(Dispatchers.IO) { databaseGate.prepare() }
                    // After a restore: its settings come back and what arrived is counted, before the lessons are updated.
                    if (prepared == DatabaseStartup.Ready) {
                        restoreFinisher.get().finishIfNeeded()
                        // The daily backup job, as the settings say (a restore may just have brought them).
                        withContext(Dispatchers.IO) {
                            automaticBackups.get().ensureScheduled()
                            // A daily backup whose upload to Drive was lost (never finished, the job gone) goes now.
                            driveConnection.get().uploadIfBehind()
                        }
                    }
                    // Settings say when "today" starts, so they are read before any screen counts cards.
                    studyCalendar.awaitLoaded()
                    value = prepared
                }
                when (val state = startup) {
                    null -> Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {}
                    is DatabaseStartup.SafetyCopyFailed, is DatabaseStartup.RestoreFailed -> DatabaseProblemScreen(problem = state, onRetry = { attempt++ })
                    DatabaseStartup.Ready -> {
                        // The lessons that come with the app are added to my decks once (they appear in the list by themselves).
                        LaunchedEffect(Unit) { withContext(Dispatchers.IO) { lessonInstaller.get().installMissing() } }
                        RememberNavHost(
                            // Android recreates the Activity when the app language changes, so this is read again.
                            language = languageManager.current(),
                            onLanguageChange = languageManager::set,
                            versionName = BuildConfig.VERSION_NAME,
                            mediaDirectory = mediaFiles.directory,
                        )
                        val report by restoreFinisher.get().report.collectAsStateWithLifecycle()
                        report?.let { RestoreReportDialog(it, onClose = restoreFinisher.get()::dismiss) }
                    }
                }
            }
        }
    }
}
