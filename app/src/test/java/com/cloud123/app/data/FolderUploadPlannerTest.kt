package com.cloud123.app.data
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class FolderUploadPlannerTest {
    private fun dir(s: String,name: String=s)=FolderUploadPlanner.Node(s,name,true)
    private fun file(s:String)=FolderUploadPlanner.Node(s,s,false)
    @Test fun preservesEmptyDirectoriesAndRelativePaths()=runBlocking {
        val plan=FolderUploadPlanner.scan(dir("root")) { when(it) {"root" -> listOf(dir("empty"),dir("nested"),file("a.txt"));"nested" -> listOf(file("b.txt"));else -> emptyList()} }
        assertEquals(listOf(listOf("root"),listOf("root","empty"),listOf("root","nested")),plan.folders)
        assertEquals(listOf("root","nested"),plan.files.last().first)
    }
    @Test fun supportsBoundedParallelDirectoryReads()=runBlocking {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        FolderUploadPlanner.scan(dir("root"), directoryConcurrency = 3) { id ->
            if (id == "root") (0..5).map { dir("d$it") } else {
                val now = active.incrementAndGet()
                peak.updateAndGet { previous -> maxOf(previous, now) }
                delay(20)
                active.decrementAndGet()
                emptyList()
            }
        }
        assertTrue(peak.get() in 2..3)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsRepeatedDirectorySource()=runBlocking {
        FolderUploadPlanner.scan(dir("root")){listOf(dir("root","loop"))};Unit
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsDuplicateSiblingNames()=runBlocking {
        FolderUploadPlanner.scan(dir("root")){listOf(file("same"),file("same"))};Unit
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsTooDeepBeforeUpload()=runBlocking {
        FolderUploadPlanner.scan(dir("0")){listOf(dir((it.toInt()+1).toString()))};Unit
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsTooManyFiles()=runBlocking {
        FolderUploadPlanner.scan(dir("root")){(0..FolderUploadPlanner.MAX_FILES).map {file("$it.txt")}};Unit
    }
    @Test fun rejectsRootAndChildTraversalNames()=runBlocking {
        for (bad in listOf("..", "a/b", "a\\b", "a\nb")) {
            try { FolderUploadPlanner.scan(dir("root", bad)) { emptyList() }; fail("root") } catch (_: IllegalArgumentException) { }
            try { FolderUploadPlanner.scan(dir("root")) { listOf(file(bad)) }; fail("child") } catch (_: IllegalArgumentException) { }
        }
    }

}
