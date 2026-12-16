package com.cloud123.app.data

import com.cloud123.app.model.PanFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RenameOperationsTest {
    private class Fake : RenameOperations.Gateway {
        var file = PanFile("1", "new.txt", false, 1, 1, 0, 0, false, "p", "", "", "", "", 0, 0, "")
        var names = emptyList<PanFile>()
        var writes = 0
        override suspend fun info(id: String) = file
        override suspend fun siblings(parent: String) = names
        override suspend fun rename(id: String, name: String) { writes++; file = file.copy(name = name) }
    }
    private val item = RenameHistoryItem("1", "old.txt", "new.txt", "p")
    private suspend fun reject(action: suspend () -> Unit) { try { action(); fail("must fail") } catch (_: Exception) { } }
    @Test fun restoreIsIdempotentAndProtectsLaterChanges() = runBlocking {
        val api = Fake()
        RenameOperations.restore(item, api); RenameOperations.restore(item, api)
        assertEquals(1, api.writes)
        api.file = api.file.copy(name = "personal.txt")
        reject { RenameOperations.restore(item, api) }; assertEquals(1, api.writes)
        api.file = api.file.copy(name = "new.txt", parentId = "elsewhere")
        reject { RenameOperations.restore(item, api) }; assertEquals(1, api.writes)
    }
    @Test fun conflictsAndCheckpointFailureNeverIssueRename() = runBlocking {
        val api = Fake()
        api.names = listOf(api.file.copy(id = "other", name = "old.txt"))
        reject { RenameOperations.restore(item, api) }; assertEquals(0, api.writes)
        api.names = emptyList(); api.file = api.file.copy(name = "old.txt")
        reject { RenameOperations.apply(item, api) { error("disk full") } }; assertEquals(0, api.writes)
    }
    @Test fun batchRenameRejectsReplacedFileBeforeCheckpoint() = runBlocking {
        val api = Fake()
        val snapshot = api.file.copy(size = 1, etag = "old-etag")
        api.file = api.file.copy(size = 2, etag = "new-etag")
        var checkpointed = false
        reject { RenameOperations.apply(item, api, expected = snapshot) { checkpointed = true } }
        assertFalse(checkpointed)
        assertEquals(0, api.writes)
    }

    @Test fun checkpointPrecedesCloudWrite() = runBlocking {
        val api = Fake(); api.file = api.file.copy(name = "old.txt")
        var checkpoint = false
        RenameOperations.apply(item, api) { assertEquals(0, api.writes); checkpoint = true }
        assertTrue(checkpoint); assertEquals("new.txt", api.file.name)
    }
    @Test fun trashedItemAndCancelledCheckpointDoNotIssueWrites() = runBlocking {
        val api = Fake(); api.file = api.file.copy(trashed = true)
        reject { RenameOperations.restore(item, api) }; assertEquals(0, api.writes)
        api.file = api.file.copy(trashed = false, name = "old.txt")
        try { RenameOperations.apply(item, api) { throw kotlinx.coroutines.CancellationException("stop") }; fail("cancel") }
        catch (_: kotlinx.coroutines.CancellationException) { }
        assertEquals(0, api.writes)
    }

}
