package com.cloud123.app.ui.preview

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class OfficeArchiveReaderTest {
    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip -> entries.forEach { (name, text) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
        } }
        return output.toByteArray()
    }
    private fun reject(block: () -> Unit) { try { block(); fail("must reject") } catch (_: Exception) { } }
    @Test fun extractsXmlOnlyAndIgnoresOtherContent() {
        val result = OfficeArchiveReader.read(zip("word/document.xml" to "<document/>", "word/media/a.png" to "image"))
        assertEquals(mapOf("word/document.xml" to "<document/>"), result)
    }
    @Test fun rejectsTraversalAndNormalizedDuplicatePaths() {
        reject { OfficeArchiveReader.read(zip("../document.xml" to "bad")) }
        reject { OfficeArchiveReader.read(zip("word/document.xml" to "first", "word\\document.xml" to "second")) }
    }
    @Test fun singleXmlCannotExceedLimit() {
        val bytes = zip("word/document.xml" to "a".repeat(OfficeArchiveReader.MAX_XML.toInt() + 1))
        reject { OfficeArchiveReader.read(bytes) }
    }
    @Test fun ignoredEntriesStillCountTowardsExpansionBudget() {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("word/media/ignored.bin"))
            val zeros = ByteArray(16 * 1024)
            repeat((OfficeArchiveReader.MAX_EXPANDED / zeros.size).toInt() + 1) { zip.write(zeros) }
            zip.closeEntry()
        }
        reject { OfficeArchiveReader.read(output.toByteArray()) }
    }
    @Test fun cancellationIsNotHidden() {
        try { OfficeArchiveReader.read(zip("a.xml" to "<a/>")) { throw CancellationException() }; fail("must cancel") }
        catch (_: CancellationException) { }
    }
    @Test fun boundedXmlAcceptsOrdinaryRelationshipsAndRejectsEntities() {
        OfficeArchiveReader.validateXml("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="r1" Target="sheets/1.xml"/></Relationships>""")
        reject { OfficeArchiveReader.validateXml("""<!DOCTYPE a [<!ENTITY secret SYSTEM "file:///private">]><a>&secret;</a>""") }
        reject { OfficeArchiveReader.validateXml("<a>".repeat(65) + "</a>".repeat(65)) }
    }
}
