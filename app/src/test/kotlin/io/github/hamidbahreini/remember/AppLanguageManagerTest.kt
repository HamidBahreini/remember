package io.github.hamidbahreini.remember

import android.view.View
import io.github.hamidbahreini.remember.settings.AppLanguage
import io.github.hamidbahreini.remember.settings.AppLanguageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class AppLanguageManagerTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `before a language is chosen the app language is English`() {
        assertEquals(AppLanguage.English, AppLanguageManager(context).current())
    }

    @Test
    fun `set changes the current language`() {
        val manager = AppLanguageManager(context)
        manager.set(AppLanguage.Persian)
        assertEquals(AppLanguage.Persian, manager.current())
        manager.set(AppLanguage.English)
        assertEquals(AppLanguage.English, manager.current())
    }

    @Test
    fun `applyDefaultIfUnset sets English but keeps my own choice`() {
        val manager = AppLanguageManager(context)
        manager.applyDefaultIfUnset()
        assertEquals(AppLanguage.English, manager.current())

        manager.set(AppLanguage.Persian)
        manager.applyDefaultIfUnset()
        assertEquals(AppLanguage.Persian, manager.current())
    }

    @Test
    @Config(qualifiers = "fa")
    fun `first launch on a Persian phone gets an English left-to-right override`() {
        val override = AppLanguageManager(context).overrideFor(context)
        assertNotNull(override)
        assertEquals("en", override!!.locales[0].language)
        assertEquals(View.LAYOUT_DIRECTION_LTR, override.layoutDirection)
    }

    @Test
    @Config(qualifiers = "en")
    fun `choosing Persian on an English screen gives a right-to-left override`() {
        val manager = AppLanguageManager(context)
        manager.set(AppLanguage.Persian)
        val override = manager.overrideFor(context)
        assertEquals("fa", override!!.locales[0].language)
        assertEquals(View.LAYOUT_DIRECTION_RTL, override.layoutDirection)
    }

    @Test
    @Config(qualifiers = "en")
    fun `no override when the screen is already in the app language`() {
        assertNull(AppLanguageManager(context).overrideFor(context))
    }

    @Test
    @Config(qualifiers = "fa")
    fun `no override when I chose Persian and the screen is Persian`() {
        val manager = AppLanguageManager(context)
        manager.set(AppLanguage.Persian)
        assertNull(manager.overrideFor(context))
    }
}
