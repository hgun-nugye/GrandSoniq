package ntu.ntth.grandsoniq.core.locale

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class AppLanguageTest {

    @Test
    fun `fromCode normalizes vi and en variants safely`() {
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("en"))
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("en-US"))
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("EN_gb"))
        assertEquals(AppLanguage.VI, AppLanguage.fromCode("vi"))
        assertEquals(AppLanguage.VI, AppLanguage.fromCode("vi-VN"))
        assertEquals(AppLanguage.VI, AppLanguage.fromCode("fr"))
        assertEquals(AppLanguage.VI, AppLanguage.fromCode(null))
    }

    @Test
    fun `fromCodeOrNull returns null for unsupported or empty values`() {
        assertEquals(AppLanguage.EN, AppLanguage.fromCodeOrNull("en"))
        assertEquals(AppLanguage.VI, AppLanguage.fromCodeOrNull("vi"))
        assertNull(AppLanguage.fromCodeOrNull(""))
        assertNull(AppLanguage.fromCodeOrNull("ja"))
        assertNull(AppLanguage.fromCodeOrNull(null))
    }

    @Test
    fun `detectDeviceDefault chooses English for English locales and Vietnamese otherwise`() {
        assertEquals(AppLanguage.EN, AppLanguage.detectDeviceDefault(Locale.US))
        assertEquals(AppLanguage.EN, AppLanguage.detectDeviceDefault(Locale.UK))
        assertEquals(AppLanguage.VI, AppLanguage.detectDeviceDefault(Locale.forLanguageTag("vi-VN")))
        assertEquals(AppLanguage.VI, AppLanguage.detectDeviceDefault(Locale.JAPANESE))
    }
}
