package com.cloud123.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TmdbAlternativeTitlesTest {
    @Test
    fun parsesMovieAlternativeTitlesAndRemovesDuplicates() {
        val root = Json.parseToJsonElement(
            """{"alternative_titles":{"titles":[{"title":"Alternate","iso_3166_1":"US"},{"title":"Alternate"},{"title":"  "}]}}""",
        ).jsonObject

        assertEquals(listOf("Alternate"), parseAlternativeTitles(root))
    }

    @Test
    fun parsesTvAlternativeTitles() {
        val root = Json.parseToJsonElement(
            """{"alternative_titles":{"results":[{"title":"Alt Title"},{"name":"Fallback Name"}]}}""",
        ).jsonObject

        assertEquals(listOf("Alt Title", "Fallback Name"), parseAlternativeTitles(root))
    }

    @Test
    fun missingAlternativeTitlesIsEmpty() {
        val root = Json.parseToJsonElement("{} ").jsonObject
        assertEquals(emptyList<String>(), parseAlternativeTitles(root))
    }
}
