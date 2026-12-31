package com.cloud123.app.data.pan115

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicInteger

class Pan115ChatFaceCacheTest {
    @get:Rule val tmp = TemporaryFolder()
    private val url = default115Faces.getValue("开心")
    private val downloads = AtomicInteger()
    private val decodes = AtomicInteger()
    private fun cache(body: String = "GIF") = ChatFaceCache(tmp.root, download = {
        downloads.incrementAndGet()
        delay(10)
        body.toByteArray()
    }, decode = { bytes ->
        decodes.incrementAndGet()
        bytes.decodeToString().takeIf { it == "GIF" || it == "PNG" }
    })

    @Test fun concurrentPanelAndBubbleShareMemoryThenReadDiskAfterRestart() = runBlocking {
        val first = cache()
        assertEquals(List(10) { "GIF" }, List(10) { async { first.load(url) } }.awaitAll())
        assertEquals("GIF", first.peek(url))
        assertEquals("GIF", first.load(url))
        assertEquals(1, decodes.get())
        assertEquals("GIF", cache("offline").load(url))
        assertEquals(1, downloads.get())
        assertEquals(2, decodes.get())
    }

    @Test fun errorsAreNotPersistedAndBrokenDiskEntryIsReplaced() = runBlocking {
        assertNull(cache("<html>").load(url))
        assertTrue(tmp.root.listFiles()!!.isEmpty())
        assertEquals("PNG", cache("PNG").load(url))
        tmp.root.listFiles()!!.single().writeText("broken")
        assertEquals("GIF", cache().load(url))
        assertEquals(3, downloads.get())
        assertEquals("GIF", tmp.root.listFiles()!!.single().readText())
    }

    @Test fun ignoresNonCatalogImages() = runBlocking {
        assertNull(cache().load("https://example.org/user.gif"))
        assertEquals(0, downloads.get())
    }
}
