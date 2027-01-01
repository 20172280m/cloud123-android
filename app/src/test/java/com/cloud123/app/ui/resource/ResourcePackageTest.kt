package com.cloud123.app.ui.resource

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyPairGenerator
import java.security.Signature
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ResourcePackageTest {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
    private fun signed(id: String = "demo", api: Int = 1, version: Int = 1): ByteArray {
        val header = JSONObject().put("id", id).put("api", api).put("name", "示例").put("version", "1.0")
            .put("description", "测试模块").put("versionCode", version).toString().toByteArray()
        val payload = ByteArrayOutputStream()
        DataOutputStream(payload).use {
            it.writeInt(0x59485031)
            it.writeInt(header.size)
            it.write(header)
            it.writeInt(112)
            it.write("dex\n".toByteArray())
            it.write(ByteArray(108))
        }
        val original = payload.toByteArray()
        val signature = Signature.getInstance("SHA256withECDSA").apply { initSign(pair.private); update(original) }
        return original + signature.sign()
    }

    @Test fun validManifestAndEntry() {
        val result = verifyResourcePackage(signed(), pair.public)
        assertEquals("示例", result.info.name)
        assertEquals("demo", result.info.id)
        assertEquals(112, result.dex.size)
    }

    @Test fun catalogUsesAVDBWithoutRewritingInstalledPackageMetadata() {
        val legacy = ResourcePackage("catalog", "扩展片库", "", "1.0.0", 1)
        assertEquals("AVDB", legacy.displayName)
        assertEquals("扩展片库", legacy.name)
        assertEquals("观影", legacy.copy(id = "hgeme", name = "观影").displayName)
        assertEquals("AVDB", legacy.copy(name = "AVDB").displayName)
    }

    @Test fun acceptsBothLegacyAndSharedSettingsPackages() {
        val legacy = verifyResourcePackage(signed("catalog", api = 1), pair.public)
        val updated = verifyResourcePackage(signed("catalog", api = 2, version = 2), pair.public)
        assertEquals(legacy.info.id, updated.info.id)
        assertTrue(updated.info.code > legacy.info.code)
    }

    @Test fun rejectsInvalidMetadataAndIncompatibleVersions() {
        for (data in listOf(signed("../demo"), signed(api = 0), signed(api = 3), signed(version = 0))) {
            assertThrows(IllegalArgumentException::class.java) { verifyResourcePackage(data, pair.public) }
        }
    }

    @Test fun rejectsCorruptFilesAndMismatchedSigner() {
        val data = signed()
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        assertThrows(IllegalArgumentException::class.java) { verifyResourcePackage(data, other.public) }
        data[22] = (data[22].toInt() xor 1).toByte()
        assertThrows(IllegalArgumentException::class.java) { verifyResourcePackage(data, pair.public) }
        assertThrows(IllegalArgumentException::class.java) { verifyResourcePackage(data.copyOf(13), pair.public) }
    }
}
