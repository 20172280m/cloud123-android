package com.cloud123.app.core

import org.junit.Assert.*
import org.junit.Test

class OrganizeCategoriesTest {
    @Test fun positiveValuesAreOrAndExclusionsAlwaysWin() {
        assertTrue(OrganizeCategories.matches("genre_ids", "16，99,!10402", listOf("99")))
        assertFalse(OrganizeCategories.matches("genre_ids", "16,99,!10402", listOf("99", "10402")))
        assertTrue(OrganizeCategories.matches("production_countries", "!CN,!JP", listOf("US")))
        assertFalse(OrganizeCategories.matches("production_countries", "!CN,!JP", listOf("US", "JP")))
    }
    @Test fun missingFactsNeverMatchNegativeOnlyRule() {
        assertFalse(OrganizeCategories.matches("release_year", "!2023", listOf("")))
        assertFalse(OrganizeCategories.matches("origin_country", "!CN", emptyList()))
    }
    @Test fun rangesWorkInBothDirectionsAndCanBeExcluded() {
        assertTrue(OrganizeCategories.matches("release_year", "2024-2020", listOf("2021")))
        assertFalse(OrganizeCategories.matches("release_year", "2020-2024,!2021-2022", listOf("2021")))
        assertTrue(OrganizeCategories.matches("release_year", "2020-2024,!2021-2022", listOf("2023")))
        assertFalse(OrganizeCategories.matches("release_year", "2020-2024", listOf("unknown")))
    }
    @Test fun filenameTokensAreCaseInsensitiveSubstringsNotRangesOrRegex() {
        assertTrue(OrganizeCategories.matches("filename", "HDR，WEB-DL,!trailer", listOf("Show.web-dl.mkv")))
        assertFalse(OrganizeCategories.matches("filename", "HDR,WEB-DL,!trailer", listOf("Show.WEB-DL.Trailer.mkv")))
        assertTrue(OrganizeCategories.matches("filename", "2020-2024", listOf("Show.2020-2024.mkv")))
    }
    @Test fun enforcesUniqueNamesAndFallbackPlacementAndValidYears() {
        OrganizeCategories.validate(OrganizePrefs.DEFAULT_CATEGORY_RULES)
        OrganizeCategories.validate(listOf("movie\u001F年份\u001Frelease_year=2020-2024，!2023", "movie\u001F其他"))
        for (rules in listOf(
            listOf("movie\u001F其他", "movie\u001F年份\u001Frelease_year=2020"),
            listOf("movie\u001F重复\u001Fgenre_ids=16", "movie\u001F重复"),
            listOf("movie\u001F年份\u001Frelease_year=!wrong", "movie\u001F其他"),
            listOf("tv\u001F缺值\u001Forigin_country=", "tv\u001F其他"))) {
            try { OrganizeCategories.validate(rules); fail("must reject") } catch (_: IllegalArgumentException) { }
        }
    }
}
