package com.yaad.app

import com.yaad.app.settings.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLanguageTest {
    @Test
    fun `English is the default language`() {
        assertEquals(AppLanguage.English, AppLanguage.Default)
    }

    @Test
    fun `fromTag finds the offered languages`() {
        assertEquals(AppLanguage.Persian, AppLanguage.fromTag("fa"))
        assertEquals(AppLanguage.English, AppLanguage.fromTag("en"))
    }

    @Test
    fun `fromTag returns null for other languages and for no language`() {
        assertNull(AppLanguage.fromTag("fr"))
        assertNull(AppLanguage.fromTag(null))
    }
}
