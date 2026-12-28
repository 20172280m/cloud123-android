package com.cloud123.app.ui.resource

import org.junit.Assert.assertEquals
import org.junit.Test

class ExtCatalogDetailAutoCommentsTest {
    @Test
    fun `resolveInlineSectionIndex matches optional detail sections`() {
        assertEquals(3, resolveInlineSectionIndex(hasTags = false, hasActors = false, hasGallery = false, hasRelated = false))
        assertEquals(4, resolveInlineSectionIndex(hasTags = true, hasActors = false, hasGallery = false, hasRelated = false))
        assertEquals(5, resolveInlineSectionIndex(hasTags = true, hasActors = false, hasGallery = true, hasRelated = false))
        assertEquals(7, resolveInlineSectionIndex(hasTags = true, hasActors = true, hasGallery = true, hasRelated = true))
    }
}
