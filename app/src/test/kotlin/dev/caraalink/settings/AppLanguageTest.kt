package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {

    @Test
    fun resolvesSupportedTagsAndRegionVariants() {
        assertEquals(AppLanguage.EN, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.ES, AppLanguage.fromTag("es-MX"))
        assertEquals(AppLanguage.AR, AppLanguage.fromTag("ar_EG"))
        assertEquals(AppLanguage.FR, AppLanguage.fromTag("FR"))
        assertEquals(AppLanguage.PT, AppLanguage.fromTag("pt-BR"))
        assertEquals(AppLanguage.DE, AppLanguage.fromTag("de-DE"))
    }

    @Test
    fun fallsBackToEnglishForUnknownOrBlankTags() {
        assertEquals(AppLanguage.EN, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.EN, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.EN, AppLanguage.fromTag("ja"))
    }
}
