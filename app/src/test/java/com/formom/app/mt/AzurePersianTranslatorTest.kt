package com.formom.app.mt

import org.junit.Assert.assertEquals
import org.junit.Test

class AzurePersianTranslatorTest {
    @Test
    fun targetLanguageIsPersianAndSourceLocaleIsNormalized() {
        val client = AzurePersianTranslator("not-a-real-key", "westeurope")
        assertEquals(
            "https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&to=fa&from=en",
            client.buildUrl("en-US")
        )
    }

    @Test
    fun normalizesChineseAliasForAzure() {
        val client = AzurePersianTranslator("not-a-real-key", "westeurope")
        assertEquals(
            "https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&to=fa&from=zh-Hans",
            client.buildUrl("zh")
        )
    }

    @Test
    fun automaticSourceDetectionOmitsFromParameter() {
        val client = AzurePersianTranslator("not-a-real-key", "westeurope")
        assertEquals(
            "https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&to=fa",
            client.buildUrl("")
        )
    }
}
