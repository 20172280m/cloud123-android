package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRepositoryTest {
    @Test
    fun parsesReleaseManifestAndChangelog() {
        val update = UpdateRepository.parseManifest(
            """
            {
              "versionCode": 103017,
              "versionName": "1.1.17",
              "tag": "v1.1.17",
              "asset": "123cloud-1.1.17.apk",
              "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
              "size": 123456,
              "changelog": ["修复更新检查", "优化下载"]
            }
            """.trimIndent(),
        )
        assertEquals(103017L, update.versionCode)
        assertEquals("1.1.17", update.versionName)
        assertEquals("v1.1.17", update.tag)
        assertEquals("123cloud-1.1.17.apk", update.asset)
        assertEquals(123456L, update.sizeBytes)
        assertEquals(listOf("修复更新检查", "优化下载"), update.changelog)
        assertEquals(
            "https://github.com/20172280m/cloud123-android/releases/download/v1.1.17/123cloud-1.1.17.apk",
            UpdateRepository.releaseAssetUrl(update),
        )
    }

    @Test
    fun versionCodeIsAuthoritativeAndVersionNameBreaksTies() {
        val update = UpdateRepository.AppUpdate(
            versionName = "1.1.17",
            versionCode = 103017,
            tag = "v1.1.17",
            asset = "123cloud-1.1.17.apk",
            sha256 = "",
            sizeBytes = 0,
            changelog = emptyList(),
        )
        assertTrue(update.isNewerThan(103016, "1.1.16"))
        assertFalse(update.isNewerThan(103017, "1.1.17"))
        assertTrue(
            update.copy(versionCode = 103017, versionName = "1.1.18")
                .isNewerThan(103017, "1.1.17"),
        )
        assertEquals(1, UpdateRepository.compareVersions("1.10.0", "1.9.99"))
        assertEquals(0, UpdateRepository.compareVersions("1.1.17", "1.1.17"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPathTraversalInAssetName() {
        UpdateRepository.parseManifest(
            """
            {"versionCode": 103017, "versionName": "1.1.17", "tag": "v1.1.17", "asset": "../evil.apk"}
            """.trimIndent(),
        )
    }
}
