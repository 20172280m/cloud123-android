package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class IntroOutroApiTest {
    private val api = IntroOutroApi()

    @Test fun parseMovieQuery() {
        val q = api.parseQuery("Inception.2010.1080p.BluRay.x264.mkv")
        assertNotNull(q)
        assertEquals("movie", q!!.kind)
        assertEquals("Inception", q.keyword)
        assertEquals("2010", q.year)
        assertEquals(0, q.episode)
    }

    @Test fun parseTvQuery() {
        val q = api.parseQuery("Severance.S02E05.1080p.WEB-DL.mkv")
        assertNotNull(q)
        assertEquals("tv", q!!.kind)
        assertEquals("Severance", q.keyword)
        assertEquals(2, q.season)
        assertEquals(5, q.episode)
    }

    @Test fun keepExplicitTmdbId() {
        val q = api.parseQuery("Some.Movie.2021.{tmdb-12345}.mkv")
        assertNotNull(q)
        assertEquals(12345, q!!.tmdbId)
        assertEquals("Some Movie", q.keyword)
        assertEquals("2021", q.year)
    }

    @Test fun parseIntroDbSegments() {
        val body = """{"intro":{"start_sec":0,"end_sec":38.4},"outro":{"start_sec":8455.452,"end_sec":8888.26}}"""
        val (introStart, intro, outroStart) = api.parseIntroDb(body)
        assertEquals(0, introStart)
        assertEquals(38, intro)
        assertEquals(8455, outroStart)
    }

    @Test fun parseIntroStartKeepsPreIntroContent() {
        // 片头不在开头时开始时间必须保留，否则会把片头前的正片一起跳掉。
        val introDb = """{"intro":{"start_sec":228.6,"end_sec":246.6},"outro":null}"""
        assertEquals(Triple(228, 246, 0), api.parseIntroDb(introDb))
        val theIntroDb = """{"intro":[{"start_ms":228600,"end_ms":246600}],"credits":[]}"""
        assertEquals(Triple(228, 246, 0), api.parseTheIntroDb(theIntroDb))
    }

    @Test fun parseTheIntroDbSegments() {
        val body = """{"intro":[{"start_ms":null,"end_ms":38000}],"credits":[{"start_ms":8455447,"end_ms":null}]}"""
        val (introStart, intro, outroStart) = api.parseTheIntroDb(body)
        assertEquals(0, introStart)
        assertEquals(38, intro)
        assertEquals(8455, outroStart)
    }

    @Test fun missingSegmentsBecomeZero() {
        val body = """{"intro":null,"outro":null}"""
        val (introStart, intro, outro) = api.parseIntroDb(body)
        assertEquals(0, introStart)
        assertEquals(0, intro)
        assertEquals(0, outro)
    }
}
