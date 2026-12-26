package com.formom.app.mt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleCloudPersianTranslatorTest {

    @Test
    fun mapsDetectedLanguageDirectlyToPersian() {
        val payload = GoogleCloudPersianTranslator.buildPayload("Bonjour le monde", "fr-CA")
        assertEquals("Bonjour le monde", payload.getString("q"))
        assertEquals("fr", payload.getString("source"))
        assertEquals("fa", payload.getString("target"))
        assertEquals("text", payload.getString("format"))
    }

    @Test
    fun letsGoogleDetectWhenWhisperLanguageIsUnknown() {
        val payload = GoogleCloudPersianTranslator.buildPayload("Hello", "und")
        assertFalse(payload.has("source"))
        assertEquals("fa", payload.getString("target"))
    }

    @Test
    fun normalizesRegionalLanguageTags() {
        val payload = GoogleCloudPersianTranslator.buildPayload("Hola", "es-MX")
        assertTrue(payload.has("source"))
        assertEquals("es", payload.getString("source"))
    }

    @Test
    fun normalizesWhisperLanguageAliases() {
        val payload = GoogleCloudPersianTranslator.buildPayload("你好", "zh")
        assertEquals("zh-CN", payload.getString("source"))
    }
}
