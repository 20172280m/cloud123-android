package com.cloud123.app.ui.preview

import org.junit.Assert.*
import org.junit.Test

class StructuredLimitsTest {
    @Test fun deeplyNestedJsonAndXmlFallBackInsteadOfRecursingUnboundedly() {
        assertNull(parseJsonTree("[".repeat(70) + "0" + "]".repeat(70)))
        assertNull(parseXmlTree("<a>".repeat(70) + "</a>".repeat(70)))
        assertNull(parseNfo("""<!DOCTYPE a [<!ENTITY secret SYSTEM "file:///private">]><movie><title>&secret;</title></movie>"""))
    }
    @Test fun tooManyJsonNodesAreRejectedBeforeBuildingTheJsonTree() {
        val input = "[" + (1..20_000).joinToString(",") + "]"
        assertTrue(jsonInputExceedsTreeBudget(input))
        assertNull(parseJsonTree(input))
    }

    @Test fun JSONPunctuationInsideStringsDoesNotConsumeTheStructuralBudget() {
        val punctuation = ",:[{}]".repeat(2_000)
        val input = "{\"text\":\"$punctuation\"}"
        assertFalse(jsonInputExceedsTreeBudget(input))
        assertNotNull(parseJsonTree(input))
    }

    @Test fun xmlTreeNodeLimitRunsBeforeDomConstruction() {
        val input = "<root>" + "<item/>".repeat(4_000) + "</root>"
        assertNull(parseXmlTree(input))
    }
    @Test fun yamlStopsAtNodeLimitAndMarksTruncation() {
        val result = parseYamlTree((1..4000).joinToString("\n") { "key$it: value" })!!
        assertTrue(result.truncated)
        assertEquals(3000, result.total)
    }
}
