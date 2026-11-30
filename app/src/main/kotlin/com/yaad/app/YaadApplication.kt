package com.yaad.app

import android.app.Application
import com.yaad.app.settings.AppLanguageManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class YaadApplication : Application() {

    @Inject
    lateinit var languageManager: AppLanguageManager

    override fun onCreate() {
        super.onCreate()
        // English first: on the very first launch the app sets itself to English, whatever the phone's language is.
        languageManager.applyDefaultIfUnset()
    }
}
