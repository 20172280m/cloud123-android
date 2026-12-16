package com.cloud123.app.ui.preview

import org.junit.Assert.*
import org.junit.Test

class StructuredLimitsTest {
    @Test fun deeplyNestedJsonAndXmlFallBackInsteadOfRecursingUnboundedly() {
        assertNull(parseJsonTree("[".repeat(70) + "0" + "]".repeat(70)))
        assertNull(parseXmlTree("<a>".repeat(70) + "</a>".repeat(70)))
        assertNull(parseNfo("""<!DOCTYPE a [<!ENTITY secret SYSTEM "file:///private">]><movie><title>&secret;</title></movie>"""))
    }
    @Test fun tooManyJsonNodesFallBackToSourceText() {
        assertNull(parseJsonTree("[" + (1..4000).joinToString(",") + "]"))
    }
    @Test fun yamlStopsAtNodeLimitAndMarksTruncation() {
        val result = parseYamlTree((1..4000).joinToString("\n") { "key$it: value" })!!
        assertTrue(result.truncated)
        assertEquals(3000, result.total)
    }
}
