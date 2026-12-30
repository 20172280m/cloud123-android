package com.cloud123.app.ui.resource

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.KeyGenerator

class PluginLoginStoreTest {
    private val site = "https://catalog.example.test"
    private fun target(id: String = "source", path: String = "/login") = requireNotNull(PluginLoginTarget.create(id, site, site + path))

    @Test fun onlyConfiguredHttpsLoginMayFill() {
        val login = target()
        assertTrue(login.matches("$site/login/?from=home"))
        assertTrue(login.matches("$site:443/login"))
        assertTrue(login.matches("https://CATALOG.example.test/login"))
        listOf("$site/register", "$site/", "$site/LOGIN", "$site/login/reset", "$site/a/../login",
            "$site/%6cogin", "$site:8443/login", "https://catalog.example.test.other.test/login",
            "https://someone@catalog.example.test/login", "https://alias.example.test/login",
            "http://catalog.example.test/login", "about:blank", "javascript:alert(0)").forEach { url ->
            assertFalse(url, login.matches(url))
        }
    }

    @Test fun rejectInsecureSitesAndUnexpectedDestinations() {
        assertNull(PluginLoginTarget.create("", site, "$site/login"))
        assertNull(PluginLoginTarget.create("plugin", site, "https://different.test/login"))
        assertNull(PluginLoginTarget.create("plugin", "http://example.test", "http://example.test/login"))
        assertNull(PluginLoginTarget.create("plugin", site, site))
        assertFalse(target(path = "/account/sign-in").matches("$site/login"))
    }

    @Test fun encryptedRecordsAreDistinctAndBoundToTheRightSiteAndPlugin() {
        val sample = "   " + listOf(34, 39, 92, 10, 0x2028, 0x00e8).map { it.toChar() }.joinToString("") + "  "
        val entry = PluginLogin("someone@example.test", sample)
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val sealed = PluginLoginStore.seal(key, target(), entry)
        assertFalse(sealed.contains(entry.username))
        assertFalse(sealed.contains(entry.password))
        assertNotEquals(sealed, PluginLoginStore.seal(key, target(), entry))
        val login = PluginLoginStore.unseal(key, target(), sealed)
        assertEquals(entry.username, login.username)
        assertEquals(entry.password, login.password)
        val other = requireNotNull(PluginLoginTarget.create("source", "https://other.test", "https://other.test/login"))
        listOf(target(id = "other"), target(path = "/other"), other).forEach { destination ->
            assertNotEquals(target().storageId, destination.storageId)
            assertTrue(runCatching { PluginLoginStore.unseal(key, destination, sealed) }.isFailure)
        }
    }

    @Test fun rejectedBlankOrUnusableEntriesNeverBecomeSavedPasswords() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertTrue(runCatching { PluginLoginStore.seal(key, target(), PluginLogin(" ","example")) }.isFailure)
        assertTrue(runCatching { PluginLoginStore.seal(key, target(), PluginLogin("user","")) }.isFailure)
        assertTrue(runCatching { PluginLoginStore.unseal(key, target(), "invalid") }.isFailure)
        assertFalse(PluginLogin("user", "example-secret").toString().contains("example-secret"))
    }
}
