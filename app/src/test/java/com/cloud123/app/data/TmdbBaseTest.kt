package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TmdbBaseTest {
    @Test fun normalize() {
        assertEquals("", TmdbApi.normalizeBase("  "))
        assertEquals("https://example.com/3", TmdbApi.normalizeBase("example.com"))
        assertEquals("https://example.com/3", TmdbApi.normalizeBase("https://example.com/3/"))
        assertEquals("http://192.168.1.2:8080/3", TmdbApi.normalizeBase("http://192.168.1.2:8080"))
    }
}
