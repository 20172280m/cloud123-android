package com.cloud123.app.ui.resource

import org.junit.Assert.assertEquals
import org.junit.Test

class ExtCatalogDetailImageTest {
    @Test
    fun `resolveDetailImageReferer keeps initial list referer for preview images`() {
        val listUrl = "https://catalog.example/"
        val detailUrl = "https://catalog.example/v/demo-100"
        val cover = "https://cdn.example/cover.jpg"
        val sample = "https://cdn.example/sample-1.jpg"
        val detailOnly = "https://cdn.example/detail-shot-2.jpg"
        val previewUrls = setOf(cover, sample)

        assertEquals(
            listUrl,
            resolveDetailImageReferer(cover, listUrl, detailUrl, previewUrls),
        )
        assertEquals(
            listUrl,
            resolveDetailImageReferer(sample, listUrl, detailUrl, previewUrls),
        )
        assertEquals(
            detailUrl,
            resolveDetailImageReferer(detailOnly, listUrl, detailUrl, previewUrls),
        )
    }

    @Test
    fun `resolveDetailImageReferer falls back to detail referer when initial is blank`() {
        val detailUrl = "https://catalog.example/v/demo-100"
        val cover = "https://cdn.example/cover.jpg"

        assertEquals(
            detailUrl,
            resolveDetailImageReferer(cover, "", detailUrl, setOf(cover)),
        )
        assertEquals(
            "https://catalog.example/",
            resolveDetailImageReferer(cover, "https://catalog.example/", "", emptySet()),
        )
    }
}
