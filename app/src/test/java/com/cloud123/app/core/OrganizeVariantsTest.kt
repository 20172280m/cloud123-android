package com.cloud123.app.core

import org.junit.Assert.*
import org.junit.Test

class OrganizeVariantsTest {
    @Test fun onlyCollisionsReceiveConfirmedDiscLabels() {
        val targets = listOf(
            OrganizeVariants.Target("Film.CD1.mkv", "Film.2025.1080p.mkv", year="2025"),
            OrganizeVariants.Target("Film.Disc2.mkv", "Film.2025.1080p.mkv", year="2025"))
        assertEquals(listOf("Film.2025.CD01.1080p.mkv", "Film.2025.CD02.1080p.mkv"), OrganizeVariants.resolve(targets))
        assertEquals(listOf(targets.first().name), OrganizeVariants.resolve(targets.take(1)))
    }
    @Test fun episodeTemplatesUseRenderedNamesForCollisionAndKeepPlaceholder() {
        val targets = listOf(
            OrganizeVariants.Target("Show.S01E01.Part1.mkv", "Show.__SE__.mkv", "Show.S01E01.mkv"),
            OrganizeVariants.Target("Show.S01E01.Part2.mkv", "Show.__SE__.mkv", "Show.S01E01.mkv"))
        assertEquals(listOf("Show.__SE__.Part01.mkv", "Show.__SE__.Part02.mkv"), OrganizeVariants.resolve(targets))
        assertEquals(listOf("Show.__SE__.mkv", "Show.__SE__.mkv"), OrganizeVariants.resolve(listOf(targets[0], targets[1].copy(collisionName="Show.S01E02.mkv"))))
    }
    @Test fun specialOrAmbiguousNamesAreNotInventedAndParentsRemainSeparate() {
        assertEquals("", OrganizeVariants.tag("Show.S00E01.Part1.mkv", true))
        assertEquals("", OrganizeVariants.tag("Show.2025.1080p.mkv", false))
        assertEquals("会员版", OrganizeVariants.tag("Show.会员版.1080p.mkv", false))
        val a=OrganizeVariants.Target("Film.CD1.mkv","Film.mkv",parent="p")
        assertEquals(listOf("Film.mkv","Film.mkv"),OrganizeVariants.resolve(listOf(a,a.copy(parent="q"))))
    }
    @Test fun avoidsDoubleInjectionAndPreservesMultiEpisodeRange() {
        assertEquals("Show.S01E01-E03.Part01.1080p.mkv",OrganizeVariants.inject("Show.S01E01-E03.1080p.mkv","Part01","2025"))
        assertEquals("Film.CD01.mkv",OrganizeVariants.inject("Film.CD01.mkv","CD01",""))
    }
}
