package com.formom.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Checks for the current feature set:
 *  - all AI models stay bundled (the model catalog has no URLs or download code),
 *  - network code exists only in the YouTube link package and only to read captions,
 *  - remote network access is blocked in the offline model setup tests.
 */
class OfflineGuaranteeTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun blockNetwork() {
            OfflineGuard.install()
        }

        private fun requireFile(path: String): File {
            val f = File(path)
            assertTrue("Expected repository file at ${f.absolutePath} (tests run from the app module)", f.isFile)
            return f
        }
    }

    @Test
    fun androidManifestRequestsInternetOnlyForYoutubeMode() {
        val manifest = requireFile("src/main/AndroidManifest.xml").readText()
        assertTrue(
            "YouTube link mode needs the INTERNET permission",
            manifest.contains("android.permission.INTERNET")
        )
        assertTrue(manifest.contains("RECORD_AUDIO"))
    }

    @Test
    fun networkCodeExistsOnlyInYoutubePackage() {
        val forbidden = listOf(
            "HttpURLConnection",
            "openConnection",
            "java.net.URL",
            "java.net.Socket",
            "java.net.HttpURLConnection",
            "DownloadManager",
            "okhttp",
            "https://",
            "http://",
            "downloadAny",
            "downloadGzVerified"
        )
        val sourceRoot = File("src/main/java")
        assertTrue(sourceRoot.isDirectory)
        val files = sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(files.isNotEmpty())
        val hits = ArrayList<String>()
        for (file in files) {
            if (file.invariantSeparatorsPath.contains("/youtube/")) continue
            val text = file.readText()
            for (pattern in forbidden) {
                if (text.contains(pattern)) hits.add("${file.name}: $pattern")
            }
        }
        assertTrue("Network/download code outside the youtube package: $hits", hits.isEmpty())

        val youtubeFiles = files.filter { it.invariantSeparatorsPath.contains("/youtube/") }
        assertTrue(youtubeFiles.isNotEmpty())
        val downloadHits = ArrayList<String>()
        for (file in youtubeFiles) {
            val text = file.readText()
            for (pattern in listOf("DownloadManager", "okhttp", "downloadAny", "/sdcard")) {
                if (text.contains(pattern)) downloadHits.add("${file.name}: $pattern")
            }
        }
        assertTrue("YouTube code must not download files: $downloadHits", downloadHits.isEmpty())
    }

    @Test
    fun catalogContainsNoRemoteModelUrls() {
        val modelDir = File("src/main/java/com/formom/app/models")
        val files = modelDir.listFiles { f -> f.isFile && f.extension == "kt" }.orEmpty().toList()
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val text = file.readText()
            assertFalse("${file.name} contains a URL", text.contains("http://") || text.contains("https://"))
            assertFalse("${file.name} contains download code", text.contains("HttpURLConnection") || text.contains("DownloadManager"))
        }
    }

    @Test
    fun remoteNetworkAccessIsBlockedInTests() {
        assertTrue(OfflineGuard.installed)
        var blocked = false
        try {
            Socket().use { s -> s.connect(InetSocketAddress("93.184.216.34", 80), 500) }
        } catch (e: SecurityException) {
            blocked = true
        }
        assertTrue("Expected remote socket access to be blocked", blocked)

        var dnsBlocked = false
        try {
            InetAddress.getByName("github.com")
        } catch (e: SecurityException) {
            dnsBlocked = true
        }
        assertTrue("Expected DNS lookup to be blocked", dnsBlocked)
    }
}
