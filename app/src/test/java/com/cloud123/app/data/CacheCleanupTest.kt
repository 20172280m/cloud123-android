package com.cloud123.app.data

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CacheCleanupTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun diskCleanupWaitsForPlayerAndPreloadAndChecksCurrentSetting() {
        var disabled = false
        var scheduled = 0
        var cleared = 0
        val usage = PlaybackCacheUsage({ disabled }, { scheduled++ })
        val player = requireNotNull(usage.acquire { "player" })
        val preload = requireNotNull(usage.acquire { "preload" })
        disabled = true
        assertNull(usage.acquire<String> { throw AssertionError("仅内存模式不能重新开盘") })
        usage.cleanIfDisabled { cleared++ }
        player.close()
        player.close()
        assertEquals(0, scheduled)
        preload.close()
        assertEquals(1, scheduled)
        disabled = false
        usage.cleanIfDisabled { cleared++ }
        assertEquals(0, cleared)
        disabled = true
        usage.cleanIfDisabled { cleared++ }
        assertEquals(1, cleared)
    }

    @Test fun disabledOnStartupAndFailedPlayerSetupDoNotLeaveDiskInUse() {
        var disabled = true
        var cleared = 0
        val usage = PlaybackCacheUsage({ disabled }, {})
        usage.cleanIfDisabled { cleared++ }
        disabled = false
        assertTrue(runCatching { usage.acquire<String> { error("setup") } }.isFailure)
        disabled = true
        usage.cleanIfDisabled { cleared++ }
        assertEquals(2, cleared)
    }

    @Test fun startupCleansOnlyPrivateUpdateFiles() = runBlocking {
        val root = temp.newFolder()
        val updates = root.resolve("updates").apply { mkdirs() }
        val old = updates.resolve("123cloud-1.1.38.apk").apply { writeText("old") }
        val part = updates.resolve(".old.apk.mirror.part").apply { writeText("partial") }
        val note = updates.resolve("keep.txt").apply { writeText("keep") }
        val exported = root.resolve("Download/123云盘/123cloud-1.1.38.apk").apply {
            parentFile!!.mkdirs()
            writeText("public")
        }
        assertNull(UpdateCache(root, 2).sweep())
        assertFalse(old.exists())
        assertFalse(part.exists())
        assertTrue(note.exists())
        assertTrue(exported.exists())
    }

    @Test fun normalExportFailureAndCancellationAllReleaseStagingFiles() = runBlocking {
        val root = temp.newFolder()
        val cache = UpdateCache(root, 1)
        for (status in listOf("export", "cancel", "error")) {
            lateinit var file: File
            val result = runCatching {
                cache.stage { destination, _ ->
                    file = destination
                    destination.parentFile!!.mkdirs()
                    destination.writeText("apk")
                    when (status) {
                        "cancel" -> throw CancellationException()
                        "error" -> error("failed")
                        else -> Unit
                    }
                }
            }
            assertEquals(status == "export", result.isSuccess)
            assertFalse(file.exists())
        }
    }

    @Test fun interruptedExportIsNotMistakenForAnInstallerHandoff() = runBlocking {
        val root = temp.newFolder()
        val cache = UpdateCache(root, 1)
        lateinit var interrupted: File
        cache.stage { destination, _ ->
            destination.parentFile!!.mkdirs()
            destination.writeText("apk")
            interrupted = destination
        }
        // 模拟进程在下载后、唤起安装器前退出，留下相同路径的暂存文件。
        interrupted.writeText("apk")
        assertNull(UpdateCache(root, 1).sweep())
        assertFalse(interrupted.exists())
    }

    @Test fun failedInstallerLaunchDeletesPreparedCopy() = runBlocking {
        val cache = UpdateCache(temp.newFolder(), 1)
        lateinit var prepared: File
        val result = runCatching {
            cache.stage { destination, prepareForInstaller ->
                destination.parentFile!!.mkdirs()
                destination.writeText("apk")
                prepared = prepareForInstaller()
                assertEquals("apk", prepared.readText())
                assertFalse(destination.exists())
                error("installer unavailable")
            }
        }
        assertEquals("installer unavailable", result.exceptionOrNull()?.message)
        assertFalse(prepared.exists())
    }

    @Test fun cancelledInstallerHandoffRemovesPrivateFile() = runBlocking {
        val cache = UpdateCache(temp.newFolder(), 1)
        val prepared = CompletableDeferred<File>()
        val task = launch {
            cache.stage { destination, prepareForInstaller ->
                destination.parentFile!!.mkdirs()
                destination.writeText("apk")
                prepared.complete(prepareForInstaller())
                awaitCancellation()
            }
        }
        val file = prepared.await()
        assertTrue(file.exists())
        task.cancelAndJoin()
        assertFalse(file.exists())
    }

    @Test fun installerFallbackSurvivesRestartUntilTimeoutOrUpgrade() = runBlocking {
        val root = temp.newFolder()
        var now = 1_800_000_000_000L
        val cache = UpdateCache(root, 1) { now }
        suspend fun handoff(): File {
            lateinit var apk: File
            cache.stage { destination, prepareForInstaller ->
                destination.parentFile!!.mkdirs()
                destination.writeText("installer")
                apk = prepareForInstaller()
            }
            return apk
        }
        val first = handoff()
        now += UpdateCache.INSTALL_GRACE_MS - 60_000L
        val second = handoff()
        val restarted = UpdateCache(root, 1) { now }
        assertEquals(60_000L, restarted.sweep())
        assertTrue(first.exists())
        assertTrue(second.exists())
        now += 60_000L
        assertEquals(UpdateCache.INSTALL_GRACE_MS - 60_000L, restarted.sweep())
        assertFalse(first.exists())
        assertTrue(second.exists())
        assertNull(UpdateCache(root, 2) { now }.sweep())
        assertFalse(second.exists())
    }

    @Test fun cleanupDoesNotRaceOngoingDownload() = runBlocking {
        val cache = UpdateCache(temp.newFolder(), 1)
        val active = CompletableDeferred<File>()
        val finish = CompletableDeferred<Unit>()
        val download = launch {
            cache.stage { destination, _ ->
                destination.parentFile!!.mkdirs()
                val part = destination.parentFile!!.resolve(".pending.part").apply { writeText("partial") }
                active.complete(part)
                finish.await()
                assertTrue(part.exists())
            }
        }
        val part = active.await()
        val cleanup = async { cache.sweep() }
        finish.complete(Unit)
        download.join()
        cleanup.await()
        assertFalse(part.exists())
    }

    @Test fun resumableKeyPreservesPartOnCancelAndDeletesOnCompletion() = runBlocking {
        val root = temp.newFolder()
        val cache = UpdateCache(root, 1)
        lateinit var partFile: File
        val cancelled = runCatching {
            cache.stage(resumeKey = "yunhe-1.2.60.apk") { destination, _ ->
                destination.parentFile!!.mkdirs()
                partFile = File(destination.parentFile, ".${destination.name}.part")
                partFile.writeText("half")
                throw CancellationException()
            }
        }
        assertTrue(cancelled.isFailure)
        assertTrue(partFile.exists())

        cache.stage(resumeKey = "yunhe-1.2.60.apk") { destination, _ ->
            assertTrue(partFile.exists())
            destination.writeText("full")
        }
        assertFalse(partFile.exists())
    }
}
