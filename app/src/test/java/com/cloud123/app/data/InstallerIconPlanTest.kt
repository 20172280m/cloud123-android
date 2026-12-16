package com.cloud123.app.data
import org.junit.Assert.*
import org.junit.Test

class InstallerIconPlanTest {
    private fun entry(name: String) = RemoteZip.Entry(name, 0, 4, 4, 0)
    @Test fun ipaUsesPriorityAndOnlyAppRoot() {
        val big = entry("Payload/Example.app/AppIcon60x60@3x.png")
        assertEquals(big, InstallerIconPlan.ipa(listOf(entry("Payload/Example.app/icon.png"), entry("Payload/Example.app/Nested/AppIcon60x60@3x.png"), big)))
    }
    @Test fun ignoresUnrelatedPng() { assertNull(InstallerIconPlan.ipa(listOf(entry("assets/icon.png")))) }
    @Test fun hapUsesDeclaredMediaBeforeFallback() {
        val declared = entry("resources/base/media/custom.webp")
        assertEquals(declared, InstallerIconPlan.hap(listOf(entry("resources/base/media/icon.png"), declared), """{"app":{"icon":"${'$'}media:custom"}}"""))
    }
    @Test fun hapAbilityIconAndFallback() {
        val icon = entry("resources/base/media/ability.png")
        assertEquals(icon, InstallerIconPlan.hap(listOf(icon), """{"module":{"abilities":[{"icon":"${'$'}media:ability"}]}}"""))
        assertNull(InstallerIconPlan.hap(listOf(entry("resources/base/media/icon.json")), "{}"))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidBinaryXml() { AndroidIconResources.references(ByteArray(20), "application", setOf("icon")) }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidArsc() { AndroidIconResources.candidates(ByteArray(20), 0x7f010000) }
}
