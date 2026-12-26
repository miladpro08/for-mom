package com.formom.app.tts

import org.junit.Assert.assertTrue
import org.junit.Test

class AzureSpeechTtsTest {
    @Test
    fun ssmlEscapesTranscriptText() {
        val client = AzureSpeechTts("not-a-real-key", "westeurope")
        val ssml = client.buildSsml("A < B & C")
        assertTrue(ssml.contains("fa-IR-DilaraNeural"))
        assertTrue(ssml.contains("A &lt; B &amp; C"))
    }
}
