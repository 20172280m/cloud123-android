package com.cloud123.app.data

import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OrganizeExtrasTest {
    private fun file(id: String, name: String, parent: String="p", folder: Boolean=false)=PanFile(id,name,folder,0,0,0,0,false,parent,"","","","",0,0,"")
    private val config=OrganizePrefs.Config("key","root","媒体库",excludeWords=listOf("skip"))
    @Test fun scansDropsWithoutWritesAndExcludesSubfolderWordsAndSampleVideos()=runBlocking {
        val root=file("root","Show","0",true)
        val result=OrganizeExtras.scan(listOf(root),config) { id ->
            assertEquals("root",id)
            listOf(file("s","Show.srt","root"),file("v","Show.sample.mkv","root"),file("x","skip folder","root",true),file("n","Show.nfo","root"))
        }
        assertEquals(setOf("s","n"),result.discarded.map { it.id }.toSet())
        assertEquals(2,result.skipped)
    }
    @Test fun videoSuffixNeverMakesVideoEligibleForDiscard() {
        assertFalse(OrganizeScanPolicy.dropped(file("v","Show.mkv"),config.copy(dropSuffixes=listOf("mkv"))))
    }
    @Test fun companionsFollowUniqueSameDirectoryOwnerAndPreserveLanguageSuffix() {
        val video=file("v","Show.S01E01.mkv")
        val plans=OrganizeCompanions.plan(listOf(OrganizeCompanions.Video(video,"New.S02E05.mkv",2)),
            listOf(file("s","Show.S01E01.zh-CN.srt"),file("n","Show.S01E01.nfo"),file("x","Show.S01E01.trailer.nfo"),file("y","Show.S01E01.srt","different")))
        assertEquals(listOf("New.S02E05.zh-CN.srt","New.S02E05.nfo"),plans.map { it.targetName })
        assertTrue(plans.all { it.videoId=="v" && it.season==2 })
        assertTrue(OrganizeCompanions.plan(listOf(OrganizeCompanions.Video(video,"New.mkv"),OrganizeCompanions.Video(video.copy(id="v2",name="Show.S01E01.mp4"),"New.mp4")),listOf(file("s","Show.S01E01.srt"))).isEmpty())
    }
    @Test fun discardRequiresUnchangedSnapshotAndDurableCheckpoint()=runBlocking {
        val source=file("s","Show.srt");var trashed=false
        try { OrganizeDiscard.apply(source,emptyList(),{ source.copy(name="mine.srt") },{ trashed=true }) { fail("must not journal") };fail("reject") } catch (_:IllegalArgumentException) { }
        assertFalse(trashed)
        try { OrganizeDiscard.apply(source,emptyList(),{source},{trashed=true}) { error("disk full") };fail("reject") } catch (_:IllegalStateException) { }
        assertFalse(trashed)
        var journaled=false
        OrganizeDiscard.apply(source,listOf("Show"),{source},{ assertTrue(journaled);trashed=true }) { assertEquals(source.name,it.originalName);assertEquals(source.name,it.targetName);journaled=true }
        assertTrue(trashed)
    }

    @Test fun allReferenceVideoContainersAreProtectedFromSuffixCleanup() {
        for (ext in listOf("mk3d","rm","asf","mpeg","vob","3g2","mxf","wtv","mts","mpg")) {
            val source=file("v","Show.$ext")
            assertTrue(OrganizeScanPolicy.video(source.name))
            assertFalse(OrganizeScanPolicy.dropped(source,config.copy(dropSuffixes=listOf(ext))))
        }
    }
    @Test fun nestedCompanionsAreAvailableToMediaRootButNotOtherDirectory()=runBlocking {
        val root=file("root","Show","0",true)
        val snapshot=OrganizeExtras.scan(listOf(root), config.copy(dropSuffixes=emptyList())) { id ->
            when(id) {
                "root" -> listOf(file("season","Season 1","root",true))
                "season" -> listOf(file("v","Show.E01.mkv","season"), file("s","Show.E01.srt","season"))
                else -> error("unexpected directory")
            }
        }
        assertEquals(listOf("s"),snapshot.companions.getValue("root").map { it.id })
        assertEquals(listOf("s"),snapshot.companions.getValue("season").map { it.id })
        assertEquals(listOf("v"),snapshot.videos.map { it.id })
        assertTrue(snapshot.discarded.isEmpty())
    }
    @Test fun scanFailureNeverProducesPartialCleanupSnapshot()=runBlocking {
        try {
            OrganizeExtras.scan(listOf(file("root","Show","0",true)),config) { error("offline") }
            fail("reject incomplete scan")
        } catch (_: IllegalStateException) { }
    }
}
