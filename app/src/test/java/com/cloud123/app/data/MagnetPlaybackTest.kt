package com.cloud123.app.data

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.CloudProvider.GUANGYA
import com.cloud123.app.core.CloudProvider.PAN115
import com.cloud123.app.core.CloudProvider.PIKPAK
import com.cloud123.app.core.MagnetFolder
import com.cloud123.app.core.MagnetMode
import com.cloud123.app.core.MagnetPlan
import com.cloud123.app.data.guangya.GuangyaMappers
import com.cloud123.app.data.guangya.GuangyaFileBackend
import com.cloud123.app.data.guangya.GuangyaOfflineBackend
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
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
    private var player = MagnetPlayback(drives::getValue, pollMillis = 2L)

    private fun file(id: String, parent: String, name: String = "film.mkv", size: Long = 100L, dir: Boolean = false) =
        PanFile(id, name, dir, size, size, 1, 1, false, parent, "", "", "", "", 0, 0, "")

    private inner class FakeDrive(override val provider: CloudProvider) : MagnetDrive {
        override var folder = MagnetFolder("user-${provider.id}", "dir-${provider.id}", provider.shortLabel)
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
        var failInfo = false
        override suspend fun info(id: String): PanFile? {
            check(!failInfo) { "文件查询超时" }
            return items.singleOrNull { it.id == id }
        }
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

    private val guangyaOnly = sequential.copy(providers = listOf(GUANGYA))

    @Test fun guangyaReplayWithMissingHashReusesFileAndRefreshesUrl() = runBlocking {
        val drive = drives.getValue(GUANGYA)
        drive.onSubmit = { MagnetTicket("42") }
        drive.listing = { if (submitted.isEmpty()) emptyList() else listOf(drive.task("42", digest = "")) }
        assertTrue(play(guangyaOnly))
        val checked = drive.checked
        drive.mediaUrl = "https://example.invalid/refreshed"
        drive.listing = { emptyList() }
        assertTrue(play(guangyaOnly) { assertEquals(drive.mediaUrl, it.source.url); true })
        assertEquals(1, submitted.size)
        assertEquals(checked, drive.checked)
        assertEquals(2, drive.resolveCount)
    }

    @Test fun guangyaInstantCompletionAndChangedTrackersStillReuseTheRootFolder() = runBlocking {
        val drive = drives.getValue(GUANGYA)
        drive.items = listOf(file("movie", drive.folder.id, "series", dir = true), file("ep01", "movie"))
        drive.onSubmit = { MagnetTicket("known", task = drive.task("known", digest = "")) }
        assertTrue(play(guangyaOnly))
        drive.listing = { error("列表暂时不可用") }
        val same = "magnet:?dn=renamed&xt=urn:btih:" + hash.uppercase() + "&tr=https://tracker.invalid"
        assertTrue(player.run(guangyaOnly, same, { _, _ -> }) { it.file.id == "ep01" })
        assertEquals(1, submitted.size)
        assertEquals(1, drive.checked)
    }

    @Test fun guangyaExitingWhileWaitingResumesKnownTaskEvenWithoutHash() = runBlocking {
        val drive = drives.getValue(GUANGYA)
        val polling = CompletableDeferred<Unit>()
        drive.onSubmit = { MagnetTicket("known") }
        drive.listing = { id -> if (id == "known") { polling.complete(Unit); awaitCancellation() } else emptyList() }
        val job = launch { play(guangyaOnly) }
        withTimeout(700) { polling.await() }
        job.cancelAndJoin()
        drive.listing = { listOf(drive.task("known", digest = "")) }
        assertTrue(play(guangyaOnly))
        assertEquals(1, submitted.size)
    }

    @Test fun guangyaHttpReplayOnlyReadsFileAfterFirstPlay() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val calls = CopyOnWriteArrayList<String>()
        server.createContext("/") { exchange ->
            val name = exchange.requestURI.path.substringAfterLast('/')
            calls += name
            val data = when (name) {
                "list_task" -> if ("create_task" !in calls) """{"list":[]}""" else
                    """{"list":[{"taskId":"known","status":2,"fileId":"f1"}]}"""
                "create_task" -> """{"taskId":"known"}"""
                "get_file_detail" -> """{"fileId":"f1","parentId":"d1","fileName":"sample.mp4","resType":1,"size":2000}"""
                else -> "{}"
            }
            val bytes = """{"code":0,"data":$data}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:" + server.address.port
            val client = GuangyaHttpClient(base, base) { "local-device" }.apply { tokenProvider = { "local-only" } }
            val offline = GuangyaOfflineBackend(client)
            val files = GuangyaFileBackend(client)
            val playback = MagnetPlayback({ object : MagnetDrive by drives.getValue(GUANGYA) {
                override val folder = MagnetFolder("local", "d1", "测试")
                override suspend fun tasks(taskId: String) = offline.listTasks()
                override suspend fun submit(magnet: String) = offline.submitTracked(magnet, folder.id)
                override suspend fun info(id: String) = files.info(id)
            } }, pollMillis = 2)
            repeat(2) {
                assertTrue(playback.run(guangyaOnly.copy(waitSeconds = 5), link, { _, _ -> }) { it.file.id == "f1" })
            }
            assertEquals(listOf("list_task", "create_task", "list_task", "get_file_detail", "get_file_detail"), calls.toList())
        } finally { server.stop(0) }
    }

    @Test fun validatedFileSurvivesPlaybackRecreationWithoutSavingLinkOrUrl() = runBlocking {
        val index = java.nio.file.Files.createTempDirectory("replay").resolve("index.json").toFile()
        try {
            val drive = drives.getValue(GUANGYA)
            fun recreate() = MagnetPlayback(drives::getValue, 2L, MagnetReplayStore(index))
            player = recreate()
            assertTrue(play(guangyaOnly))
            val raw = index.readText()
            assertFalse(raw.contains(hash, ignoreCase = true))
            assertFalse(raw.contains(drive.folder.namespace))
            assertFalse(raw.contains(drive.mediaUrl))
            player = recreate()
            drive.listing = { error("已清理任务记录") }
            drive.mediaUrl = "https://example.invalid/new"
            assertTrue(play(guangyaOnly) { it.source.url == drive.mediaUrl })
            assertEquals(1, submitted.size)
            assertEquals(1, drive.checked)
        } finally {
            index.delete()
            index.parentFile.delete()
        }
    }

    @Test fun changedAccountOrDirectoryDoesNotUseAnOldFile() = runBlocking {
        val drive = drives.getValue(GUANGYA)
        assertTrue(play(guangyaOnly))
        drive.folder = drive.folder.copy(namespace = "second-user")
        assertTrue(play(guangyaOnly))
        drive.folder = drive.folder.copy(id = "new-dir")
        drive.items = listOf(file("movie", drive.folder.id))
        assertTrue(play(guangyaOnly))
        assertEquals(3, submitted.size)
    }

    @Test fun trashedRootDoesNotReuseStaleCompletion() = runBlocking {
        val drive = drives.getValue(GUANGYA)
        assertTrue(play(guangyaOnly))
        drive.items = listOf(file("movie", drive.folder.id).copy(trashed = true), file("new", drive.folder.id))
        drive.listing = { listOf(drive.task()) }
        drive.onSubmit = { MagnetTicket(fileId = "new") }
        assertTrue(play(guangyaOnly) { it.file.id == "new" })
        assertEquals(2, submitted.size)
    }

    @Test fun failedGuangyaChecksNeverCreateAnotherTask() = runBlocking {
        val drive = drives.getValue(GUANGYA)
        drive.listing = { error("网盘正在维护") }
        assertFalse(play(guangyaOnly))
        assertEquals(0, submitted.size)
        drive.listing = { emptyList() }
        assertTrue(play(guangyaOnly))
        drive.failInfo = true
        assertFalse(play(guangyaOnly))
        drive.failInfo = false
        assertTrue(play(guangyaOnly))
        assertEquals(1, submitted.size)
    }

    @Test fun overlappingClicksShareASingleSubmission() = runBlocking {
        val drive = drives.getValue(GUANGYA)
        drive.onSubmit = { delay(30); MagnetTicket(fileId = "movie") }
        val clicks = List(2) { launch { assertTrue(play(guangyaOnly)) } }
        clicks.forEach { it.join() }
        assertEquals(1, submitted.size)
        assertEquals(2, drive.resolveCount)
    }

    @Test fun replayKnownGuangyaResultBeforeCreatingOtherParallelTasks() = runBlocking {
        assertTrue(play(guangyaOnly))
        assertTrue(play(parallel))
        assertEquals(listOf(GUANGYA), submitted.map { it.first })
        assertEquals(listOf(GUANGYA, GUANGYA), attempted)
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
            player = MagnetPlayback(drives::getValue, pollMillis = 2L) // 每轮独立测试首次并行起播。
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
