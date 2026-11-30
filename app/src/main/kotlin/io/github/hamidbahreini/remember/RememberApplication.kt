package io.github.hamidbahreini.remember

import android.app.Application
import io.github.hamidbahreini.remember.settings.AppLanguageManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class RememberApplication : Application() {

    @Inject
    lateinit var languageManager: AppLanguageManager

    override fun onCreate() {
        super.onCreate()
        // English first: on the very first launch the app sets itself to English, whatever the phone's language is.
        languageManager.applyDefaultIfUnset()
    }
}
