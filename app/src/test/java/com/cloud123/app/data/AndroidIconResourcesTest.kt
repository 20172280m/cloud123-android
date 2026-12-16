package com.cloud123.app.data

import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Test

class AndroidIconResourcesTest {
    private fun fixture(): Map<String, ByteArray> {
        val output = linkedMapOf<String, ByteArray>()
        ZipInputStream(javaClass.getResourceAsStream("/android-icon-resources.zip")!!).use { stream ->
            while (true) { val entry = stream.nextEntry ?: break; output[entry.name] = stream.readBytes() }
        }
        return output
    }
    @Test fun resolvesActualApkManifestIconToResourcePath() {
        val fixture = fixture()
        val ids = AndroidIconResources.references(fixture.getValue("AndroidManifest.xml"), "application", setOf("icon", "roundIcon"))
        assertTrue("真实清单应含 icon reference", ids.isNotEmpty())
        val candidates = ids.flatMap { AndroidIconResources.candidates(fixture.getValue("resources.arsc"), it) }
        assertTrue("真实资源表应能找到 launcher 图标", candidates.any { it.path.startsWith("res/") && it.path.contains("launcher") })
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsTruncatedActualResourceTable() {
        val fixture = fixture(); AndroidIconResources.candidates(fixture.getValue("resources.arsc").copyOf(64), 0x7f010000)
    }
}
