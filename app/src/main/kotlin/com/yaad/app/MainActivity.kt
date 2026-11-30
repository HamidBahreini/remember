package com.yaad.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.yaad.app.data.db.DatabaseGate
import com.yaad.app.data.db.DatabaseStartup
import com.yaad.app.data.repositories.LessonInstaller
import com.yaad.app.media.MediaFiles
import com.yaad.app.settings.AppLanguageManager
import com.yaad.app.ui.navigation.YaadNavHost
import com.yaad.app.ui.screens.startup.DatabaseProblemScreen
import com.yaad.app.ui.theme.YaadTheme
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

/** The app's only Activity. Every screen is a Compose destination inside [YaadNavHost]. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var languageManager: AppLanguageManager

    @Inject
    lateinit var databaseGate: DatabaseGate

    @Inject
    lateinit var lessonInstaller: dagger.Lazy<LessonInstaller>

    @Inject
    lateinit var mediaFiles: MediaFiles

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        // Hilt has not injected languageManager yet at this point, so a manager is created directly.
        AppLanguageManager(newBase).overrideFor(newBase)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YaadTheme {
                // The screens use the database, so they only appear once the gate allows opening it.
                var attempt by remember { mutableIntStateOf(0) }
                val startup by produceState<DatabaseStartup?>(initialValue = null, attempt) {
                    value = withContext(Dispatchers.IO) { databaseGate.prepare() }
                }
                when (val state = startup) {
                    null -> Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {}
                    is DatabaseStartup.SafetyCopyFailed -> DatabaseProblemScreen(problem = state, onRetry = { attempt++ })
                    DatabaseStartup.Ready -> {
                        // The lessons that come with the app are added to my decks once (they appear in the list by themselves).
                        LaunchedEffect(Unit) { withContext(Dispatchers.IO) { lessonInstaller.get().installMissing() } }
                        YaadNavHost(
                            // Android recreates the Activity when the app language changes, so this is read again.
                            language = languageManager.current(),
                            onLanguageChange = languageManager::set,
                            versionName = BuildConfig.VERSION_NAME,
                            mediaDirectory = mediaFiles.directory,
                        )
                    }
                }
            }
        }
    }
}
