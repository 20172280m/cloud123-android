package com.cloud123.app.data

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.CloudProvider.GUANGYA
import com.cloud123.app.core.CloudProvider.PAN115
import com.cloud123.app.core.CloudProvider.PIKPAK
import com.cloud123.app.core.MagnetFolder
import com.cloud123.app.core.MagnetMode
import com.cloud123.app.core.MagnetPlan
import com.cloud123.app.data.guangya.GuangyaMappers
import com.cloud123.app.data.pan115.Pan115Mappers
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

class MagnetPlaybackTest {
    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val link = "magnet:?xt=urn:btih:$hash"
    private val order = listOf(PIKPAK, PAN115, GUANGYA)
    private val sequential = MagnetPlan(MagnetMode.SEQUENTIAL, order, 1)
    private val parallel = sequential.copy(mode = MagnetMode.PARALLEL)
    private val submitted = mutableListOf<Pair<CloudProvider, String>>()
    private val attempted = mutableListOf<CloudProvider>()
    private val statuses = mutableMapOf<CloudProvider, String>()
    private val drives = order.associateWith { FakeDrive(it) }
    private val player = MagnetPlayback(drives::getValue, pollMillis = 2L)

    private fun file(id: String, parent: String, name: String = "film.mkv", size: Long = 100L, dir: Boolean = false) =
        PanFile(id, name, dir, size, size, 1, 1, false, parent, "", "", "", "", 0, 0, "")

    private inner class FakeDrive(override val provider: CloudProvider) : MagnetDrive {
        override val folder = MagnetFolder("user-${provider.id}", "dir-${provider.id}", provider.shortLabel)
        var accountValid = true
        var items = listOf(file("movie", folder.id))
        var listing: suspend (String) -> List<OfflineTask> = { emptyList() }
        var onSubmit: suspend () -> MagnetTicket = { MagnetTicket(fileId = "movie") }
        var mediaUrl = "https://example.invalid/media"
        var resolveCount = 0
        var siblingsSeen = emptyList<String>()
        var checked = 0
        override fun checkAccount() { check(accountValid) { "未登录" } }
        override suspend fun tasks(taskId: String): List<OfflineTask> {
            checked++
            return listing(taskId)
        }
        override suspend fun submit(magnet: String): MagnetTicket {
            assertEquals(link, magnet)
            submitted += provider to folder.id
            return onSubmit()
        }
        override suspend fun info(id: String) = items.singleOrNull { it.id == id }
        override suspend fun children(parentId: String) = items.filter { it.parentId == parentId }
        override suspend fun resolve(file: PanFile, siblings: List<PanFile>): MediaSource {
            resolveCount++
            siblingsSeen = siblings.map { it.id }
            return MediaSource(mediaUrl, emptyList(), siblings, 0)
        }
        fun task(id: String = "task", status: Int = 2, fileId: String = "movie", digest: String = hash) =
            OfflineTask(id, "film.mkv", 100, 100, 100, 0, status, "", 0, 0, 0, fileId, folder.id, digest)
    }

    private suspend fun play(plan: MagnetPlan = sequential, opened: suspend (MagnetVideo) -> Boolean = { true }) =
        player.run(plan, link, { p, message -> statuses[p] = message }) {
            attempted += it.provider
            assertEquals(drives.getValue(it.provider).folder.namespace, it.namespace)
            opened(it)
        }

    @Test fun orderTimeoutAndSelectionRoundTrip() {
        for (mode in MagnetMode.entries) {
            val plan = MagnetPlan(mode, listOf(GUANGYA, PAN115), 30)
            assertEquals(plan, MagnetPlan.decode(plan.encode()))
        }
        assertNull(MagnetPlan.decode("PARALLEL|15|baidu,cloud123"))
        assertNull(MagnetPlan.decode("bad"))
        assertNull(MagnetPlan.decode("SEQUENTIAL|-1|pan115"))
    }

    @Test fun instantPikPakOnlySubmitsOnceAndDoesNotAutoplayUnrelatedFiles() = runBlocking {
        val drive = drives.getValue(PIKPAK)
        drive.items += file("other", drive.folder.id, size = 5000)
        assertTrue(play())
        assertEquals(listOf(PIKPAK to "dir-pikpak"), submitted)
        assertEquals(listOf("movie"), drive.siblingsSeen)
        assertEquals(listOf(PIKPAK), attempted)
    }

    @Test fun parallelFastestPlayableWinsAndEachGetsItsOwnFolder() = runBlocking {
        for (winner in order) {
            submitted.clear()
            attempted.clear()
            val allSubmitted = CompletableDeferred<Unit>()
            drives.forEach { (p, drive) -> drive.onSubmit = {
                if (submitted.size == 3) allSubmitted.complete(Unit)
                allSubmitted.await()
                if (p != winner) MagnetTicket("pending") else MagnetTicket(fileId = "movie")
            } }
            withTimeout(700) { assertTrue(play(parallel)) }
            assertEquals(order.map { it to "dir-${it.id}" }.toSet(), submitted.toSet())
            assertEquals(listOf(winner), attempted)
        }
    }

    @Test fun selectedSubsetWithDifferentDirectoriesHonorsOrder() = runBlocking {
        drives.getValue(GUANGYA).onSubmit = { error("不可用") }
        assertTrue(play(sequential.copy(providers = listOf(GUANGYA, PAN115, PAN115))))
        assertEquals(listOf(GUANGYA to "dir-guangya", PAN115 to "dir-pan115"), submitted)
        assertEquals(listOf(PAN115), attempted)
    }

    @Test fun laterPollMatches115HashAndExactFileOnly() = runBlocking {
        drives.getValue(PAN115).apply {
            onSubmit = { MagnetTicket() }
            listing = {
                val wrong = task(id = "unrelated", digest = "A".repeat(40), fileId = "wrong")
                if (checked <= 2) listOf(wrong) else listOf(wrong, task(id = hash, fileId = ""))
            }
        }
        assertTrue(play(sequential.copy(providers = listOf(PAN115))))
        assertEquals(listOf(PAN115), attempted)
        assertEquals(1, submitted.size)
    }

    @Test fun parallelSlowPreflightStillSubmitsAfterAnotherDriveStarts() = runBlocking {
        val opened = CompletableDeferred<Unit>()
        drives.getValue(GUANGYA).listing = { opened.await(); emptyList() }
        assertTrue(play(parallel) { opened.complete(Unit); true })
        assertEquals(3, submitted.size)
        assertEquals(0, drives.getValue(GUANGYA).resolveCount)
        assertEquals(1, attempted.size)
    }

    @Test fun parallelSimultaneousSuccessOpensOnePlayer() = runBlocking {
        assertTrue(play(parallel))
        assertEquals(3, submitted.size)
        assertEquals(1, attempted.size)
    }

    @Test fun failedStartupTriesPreparedRunnerUpWithoutResubmitting() = runBlocking {
        assertTrue(play(parallel) { attempted.size == 2 })
        assertEquals(2, attempted.distinct().size)
        assertEquals(3, submitted.size)
    }

    @Test fun sequentialSkipsLoggedOutAndRejectedThenStopsOnSuccess() = runBlocking {
        drives.getValue(PIKPAK).accountValid = false
        drives.getValue(PAN115).onSubmit = { error("额度不足") }
        assertTrue(play())
        assertEquals(listOf(PAN115, GUANGYA), submitted.map { it.first })
        assertEquals(listOf(GUANGYA), attempted)
    }

    @Test fun sequentialTimeoutAdvancesOnce() = runBlocking {
        drives.getValue(PIKPAK).onSubmit = { awaitCancellation() }
        assertTrue(play())
        assertTrue(statuses.getValue(PIKPAK).contains("超时"))
        assertEquals(listOf(PIKPAK, PAN115), submitted.map { it.first })
        assertEquals(listOf(PAN115), attempted)
    }

    @Test fun reuseMatchingCompletedTaskWithoutSubmitting() = runBlocking {
        val drive = drives.getValue(PAN115)
        drive.listing = { listOf(drive.task(digest = hash.uppercase())) }
        assertTrue(play(sequential.copy(providers = listOf(PAN115))))
        assertTrue(submitted.isEmpty())
        assertEquals(listOf(PAN115), attempted)
    }

    @Test fun guangyaTracksTaskIdEvenWhenHashIsMissing() = runBlocking {
        val drive = drives.getValue(GUANGYA)
        drive.onSubmit = { MagnetTicket("known") }
        drive.listing = { id ->
            if (id.isEmpty()) emptyList() else listOf(
                drive.task("wrong", fileId = "unrelated", digest = ""),
                drive.task("known", status = if (drive.checked > 2) 2 else 4, digest = ""),
            )
        }
        assertTrue(play(sequential.copy(providers = listOf(GUANGYA))))
        assertEquals(3, drive.checked)
        assertEquals(listOf(GUANGYA), attempted)
    }

    @Test fun wrongFolderAmbiguousFileAndMissingSourceNeverWin() = runBlocking {
        drives.getValue(PIKPAK).items = listOf(file("movie", "other-account"))
        drives.getValue(PAN115).apply {
            items += file("identical", folder.id)
            onSubmit = { MagnetTicket(task = task(fileId = "")) }
        }
        drives.getValue(GUANGYA).mediaUrl = ""
        assertFalse(play(parallel))
        assertTrue(attempted.isEmpty())
    }

    @Test fun findLargestNestedVideoAndIgnoreTrashAndNonVideoFiles() = runBlocking {
        drives.getValue(PIKPAK).apply {
            items = listOf(
                file("movie", folder.id, "series", dir = true), file("sub", "movie", "season", dir = true),
                file("sample", "movie", size = 5), file("full", "sub", "01.mp4", 500),
                file("trash", "sub", size = 600).copy(trashed = true), file("archive", "movie", "film.zip", 700),
            )
        }
        assertTrue(play { assertEquals("full", it.file.id); true })
    }

    @Test fun noVideoFailedTaskAndAccountChangeDoNotPlay() = runBlocking {
        drives.getValue(PIKPAK).apply { items = listOf(file("movie", folder.id, "readme.txt")) }
        drives.getValue(PAN115).apply { onSubmit = { MagnetTicket(task = task(status = 1)) } }
        drives.getValue(GUANGYA).apply { listing = { accountValid = false; emptyList() } }
        assertFalse(play())
        assertEquals(listOf(PIKPAK, PAN115), submitted.map { it.first })
        assertTrue(attempted.isEmpty())
    }

    @Test fun cancelNeverSubmitsToNextOrOpensAPlayer() = runBlocking {
        val first = CompletableDeferred<Unit>()
        drives.getValue(PIKPAK).onSubmit = { first.complete(Unit); awaitCancellation() }
        val job = launch { play() }
        first.await()
        job.cancelAndJoin()
        delay(10)
        assertEquals(listOf(PIKPAK), submitted.map { it.first })
        assertTrue(attempted.isEmpty())
    }

    @Test fun invalidLinkAndManualModeNeverWrite() = runBlocking {
        assertTrue(runCatching { player.run(parallel, "not-a-link", { _, _ -> }) { true } }.isFailure)
        assertTrue(runCatching { player.run(parallel, "magnet:?dn=btih:$hash", { _, _ -> }) { true } }.isFailure)
        assertTrue(runCatching { play(sequential.copy(mode = MagnetMode.MANUAL)) }.isFailure)
        assertTrue(submitted.isEmpty())
    }

    @Test fun mapperPreservesSourceIdentityFor115AndGuangya() {
        val guangya = GuangyaMappers.toOfflineTask(buildJsonObject {
            put("taskId", "42"); put("url", link); put("status", 2); put("fileId", "23")
        })!!
        val pan = Pan115Mappers.toOfflineTask(buildJsonObject {
            put("info_hash", hash); put("wp_path_id", "234"); put("status", 2); put("file_id", "456")
        })!!
        assertEquals(hash.uppercase(), guangya.infoHash)
        assertEquals(hash, pan.infoHash)
        assertEquals("234", pan.parentFileId)
        assertEquals("456", pan.fileId)
    }
}
