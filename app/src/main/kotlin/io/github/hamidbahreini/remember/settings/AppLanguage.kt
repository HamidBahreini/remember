package io.github.hamidbahreini.remember.settings

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.StringRes
import io.github.hamidbahreini.remember.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** The languages the app's own screens can be shown in. */
enum class AppLanguage(val tag: String, @param:StringRes val labelRes: Int) {
    English("en", R.string.language_en),
    Persian("fa", R.string.language_fa);

    companion object {
        /** English first; Persian is one tap away in the menu (changed on 2026-11-29, see docs/PROGRESS.md). */
        val Default = English

        /** Returns the language for a language code like "fa", or null if the app doesn't offer it. */
        fun fromTag(tag: String?): AppLanguage? = entries.firstOrNull { it.tag == tag }
    }
}

/**
 * Reads and changes the app's own language with Android's per-app language setting (Android 13+).
 * Android remembers the choice and also shows it in the system settings of the app.
 */
@Singleton
class AppLanguageManager @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val localeManager: LocaleManager = context.getSystemService(LocaleManager::class.java)

    fun current(): AppLanguage {
        val locales = localeManager.applicationLocales
        val tag = if (locales.isEmpty) null else locales[0].language
        return AppLanguage.fromTag(tag) ?: AppLanguage.Default
    }

    /** Android recreates the open Activity so the new language shows at once. */
    fun set(language: AppLanguage) {
        localeManager.applicationLocales = LocaleList.forLanguageTags(language.tag)
    }

    /** Before I choose a language myself, the app uses [AppLanguage.Default] instead of the phone's language. */
    fun applyDefaultIfUnset() {
        if (localeManager.applicationLocales.isEmpty) set(AppLanguage.Default)
    }

    /**
     * Returns a language override for a new Activity whose [base] context is not in the app's language,
     * or null when Android already shows the right language (the normal case).
     *
     * This covers the very first launch: [applyDefaultIfUnset] runs at startup, but Android applies
     * the new language too late for the first screen, which would open in the phone's language.
     */
    fun overrideFor(base: Context): Configuration? {
        val wanted = current()
        val shown = base.resources.configuration.locales[0].language
        if (shown == wanted.tag) return null
        // setLocales also sets the layout direction (right-to-left for Persian).
        return Configuration().apply { setLocales(LocaleList.forLanguageTags(wanted.tag)) }
    }
}
