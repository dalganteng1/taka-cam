package com.takacam.pro

import com.takacam.pro.data.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun semverComparisonHandlesPatchMinorMajorAndMultiDigitVersions() {
        assertTrue(UpdateChecker.isNewerVersion("v2.3.1", "2.3.0"))
        assertTrue(UpdateChecker.isNewerVersion("v2.10.0", "2.3.0"))
        assertTrue(UpdateChecker.isNewerVersion("3.0.0", "2.9.9"))
        assertFalse(UpdateChecker.isNewerVersion("v2.3.0", "2.3.0"))
        assertFalse(UpdateChecker.isNewerVersion("v2.2.1", "2.3.0"))
        assertFalse(UpdateChecker.isNewerVersion("v1.9.9", "2.0.0"))
    }

    @Test
    fun parseReleaseJsonExtractsDirectApkUrlWhenNewer() {
        val sampleJson = """
            {
              "tag_name": "v2.4.0",
              "name": "Taka Cam v2.4.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/dalganteng1/taka-cam/releases/tag/v2.4.0",
              "body": "## What's New\n- Improved 4K bitrate\n- Better low-light T-LOG",
              "assets": [
                {
                  "name": "SHA256SUMS.txt",
                  "browser_download_url": "https://github.com/dalganteng1/taka-cam/releases/download/v2.4.0/SHA256SUMS.txt"
                },
                {
                  "name": "TakaCam-v2.4.0-release.apk",
                  "browser_download_url": "https://github.com/dalganteng1/taka-cam/releases/download/v2.4.0/TakaCam-v2.4.0-release.apk"
                }
              ]
            }
        """.trimIndent()

        val update = UpdateChecker.parseReleaseJson(sampleJson, currentVersion = "2.3.0")
        assertNotNull(update)
        assertEquals("2.4.0", update!!.latestVersion)
        assertEquals("v2.4.0", update.tagName)
        assertEquals("Taka Cam v2.4.0", update.releaseName)
        assertEquals(
            "https://github.com/dalganteng1/taka-cam/releases/download/v2.4.0/TakaCam-v2.4.0-release.apk",
            update.downloadUrl
        )
        assertTrue(update.releaseNotes.contains("Improved 4K bitrate"))
    }

    @Test
    fun parseReleaseJsonReturnsNullWhenAlreadyUpToDateOrDraftOrPrerelease() {
        val upToDateJson = """
            {
              "tag_name": "v2.3.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/dalganteng1/taka-cam/releases/tag/v2.3.0",
              "assets": []
            }
        """.trimIndent()
        assertNull(UpdateChecker.parseReleaseJson(upToDateJson, currentVersion = "2.3.0"))

        val draftJson = """{"tag_name":"v9.0.0","draft":true,"prerelease":false}"""
        assertNull(UpdateChecker.parseReleaseJson(draftJson, currentVersion = "2.3.0"))

        val preJson = """{"tag_name":"v9.0.0","draft":false,"prerelease":true}"""
        assertNull(UpdateChecker.parseReleaseJson(preJson, currentVersion = "2.3.0"))
    }

    @Test
    fun untrustedAssetUrlFallsBackToTrustedReleasePage() {
        val maliciousJson = """
            {
              "tag_name": "v2.5.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/dalganteng1/taka-cam/releases/tag/v2.5.0",
              "assets": [
                {
                  "name": "TakaCam-v2.5.0-release.apk",
                  "browser_download_url": "https://evil.example.com/fake.apk"
                }
              ]
            }
        """.trimIndent()

        val update = UpdateChecker.parseReleaseJson(maliciousJson, currentVersion = "2.3.0")
        assertNotNull(update)
        assertEquals(
            "https://github.com/dalganteng1/taka-cam/releases/tag/v2.5.0",
            update!!.downloadUrl
        )
        assertFalse(UpdateChecker.isTrustedDownloadUrl("https://evil.example.com/fake.apk"))
    }
}
