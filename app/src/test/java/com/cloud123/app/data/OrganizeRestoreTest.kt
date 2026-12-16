package com.cloud123.app.data

import com.cloud123.app.core.OrganizeHistoryStore.Row
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OrganizeRestoreTest {
    private fun file(id: String, name: String, parent: String, folder: Boolean = false, trashed: Boolean = false) =
        PanFile(id, name, folder, 1, 1, 0, 0, false, parent, "", "", "", "", 0, 0, "", trashed = trashed)
    private class Fake : OrganizeRestore.Gateway {
        val files = linkedMapOf<String, PanFile>()
        val writes = mutableListOf<String>()
        var renameFailure = false
        var listFailure: Exception? = null
        var afterMove: (() -> Unit)? = null
        override suspend fun info(id: String) = files[id]
        override suspend fun list(parent: String): List<PanFile> {
            listFailure?.let { throw it }
            return files.values.filter { it.parentId == parent && !it.trashed }
        }
        override suspend fun recover(id: String) { writes += "recover:$id"; files[id] = files.getValue(id).copy(trashed = false) }
        override suspend fun mkdir(parent: String, name: String): String {
            val id = "new${files.size}"
            writes += "mkdir:$parent/$name"
            files[id] = PanFile(id, name, true, 0, 0, 0, 0, false, parent, "", "", "", "", 0, 0, "")
            return id
        }
        override suspend fun move(id: String, parent: String) { writes += "move:$id/$parent"; files[id] = files.getValue(id).copy(parentId = parent); afterMove?.invoke() }
        override suspend fun rename(id: String, name: String) {
            if (renameFailure) error("rename failed")
            writes += "rename:$id/$name"; files[id] = files.getValue(id).copy(name = name)
        }
    }
    private val row = Row("f", "before.mkv", "after.mkv", false, "source", "target")
    private fun ready() = Fake().apply {
        files["f"] = file("f", "after.mkv", "target")
        files["source"] = file("source", "Original", "0", folder = true)
    }
    private suspend fun reject(block: suspend () -> Unit) {
        try { block(); fail("must reject") } catch (_: IllegalStateException) { } catch (_: IllegalArgumentException) { }
    }
    @Test fun restoresMoveThenNameAndBecomesIdempotent() = runBlocking {
        val api = ready()
        assertEquals(OrganizeRestore.State.RESTORE, OrganizeRestore.restore(row, api))
        assertEquals(listOf("move:f/source", "rename:f/before.mkv"), api.writes)
        assertEquals(OrganizeRestore.State.ALREADY, OrganizeRestore.restore(row, api))
        assertEquals(2, api.writes.size)
    }
    @Test fun restoresMoveThatSucceededBeforeRenameFailed() = runBlocking {
        val api = ready()
        // The forward move succeeded, but the target rename never ran.
        api.files["f"] = file("f", row.originalName, row.targetParentId)
        assertEquals(OrganizeRestore.State.RESTORE, OrganizeRestore.state(row, api.files.getValue("f")))
        assertEquals(OrganizeRestore.State.RESTORE, OrganizeRestore.restore(row, api))
        assertEquals(listOf("move:f/source"), api.writes)
        assertEquals(row.originalName, api.files.getValue("f").name)
        assertEquals(row.sourceParentId, api.files.getValue("f").parentId)
    }

    @Test fun leavesUserRenamedOrMovedFileUntouched() = runBlocking {
        val api = ready()
        api.files["f"] = api.files.getValue("f").copy(name = "personal.mkv")
        assertEquals(OrganizeRestore.State.CHANGED, OrganizeRestore.restore(row, api))
        api.files["f"] = api.files.getValue("f").copy(name = row.targetName, parentId = "elsewhere")
        assertEquals(OrganizeRestore.State.CHANGED, OrganizeRestore.restore(row, api))
        assertTrue(api.writes.isEmpty())
    }
    @Test fun acceptsKnownMoveBeforeRenameButRejectsOtherCrossedState() = runBlocking {
        for (folder in listOf(false, true)) {
            val log = row.copy(isFolder = folder)
            val api = ready()
            api.files["f"] = file("f", row.originalName, row.targetParentId, folder)
            assertEquals(OrganizeRestore.State.RESTORE, OrganizeRestore.state(log, api.files.getValue("f")))
            api.files["f"] = file("f", row.targetName, row.sourceParentId, folder)
            assertEquals(OrganizeRestore.State.CHANGED, OrganizeRestore.restore(log, api))
            assertTrue(api.writes.isEmpty())
        }
    }
    @Test fun confirmedMoveUpdatesJournalBeforeRenameRetry() = runBlocking {
        val api = ready().apply { renameFailure = true }
        var journal = row
        reject { OrganizeRestore.restore(journal, api) { journal = it } }
        assertEquals(row.sourceParentId, journal.targetParentId)
        api.renameFailure = false
        OrganizeRestore.restore(journal, api)
        assertEquals(listOf("move:f/source", "rename:f/before.mkv"), api.writes)
    }
    @Test fun recoversTrashedParentAndFileBeforeRestoring() = runBlocking {
        val api = ready()
        api.files["source"] = api.files.getValue("source").copy(trashed = true)
        api.files["f"] = api.files.getValue("f").copy(trashed = true)
        OrganizeRestore.restore(row, api)
        assertEquals(listOf("recover:source", "recover:f", "move:f/source", "rename:f/before.mkv"), api.writes)
    }
    @Test fun refusesBothOriginalAndIntermediateNameConflicts() = runBlocking {
        for (name in listOf(row.originalName, row.targetName)) {
            val api = ready(); api.files["other"] = file("other", name, "source")
            reject { OrganizeRestore.restore(row, api) }
            assertTrue(api.writes.isEmpty())
        }
    }
    @Test fun doesNotTreatUnreadableDirectoryAsEmpty() = runBlocking {
        val api = ready().apply { listFailure = IllegalStateException("offline") }
        reject { OrganizeRestore.restore(row, api) }
        assertTrue(api.writes.isEmpty())
    }
    @Test fun propagatesCancellationWithoutCloudWrites() = runBlocking {
        val api = ready().apply { listFailure = CancellationException("cancel") }
        try { OrganizeRestore.restore(row, api); fail("must cancel") } catch (_: CancellationException) { }
        assertTrue(api.writes.isEmpty())
    }
    @Test fun rebuildCheckpointSurvivesMoveSuccessRenameFailure() = runBlocking {
        val api = ready(); api.files.remove("source"); api.renameFailure = true
        var journal = row.copy(sourceChain = listOf("Library", "Original"))
        reject { OrganizeRestore.restore(journal, api) { journal = it } }
        assertNotEquals("source", journal.sourceParentId)
        assertEquals(journal.sourceParentId, api.files.getValue("f").parentId)
        val creates = api.writes.count { it.startsWith("mkdir:") }
        api.renameFailure = false
        OrganizeRestore.restore(journal, api) { journal = it }
        assertEquals(creates, api.writes.count { it.startsWith("mkdir:") })
        assertEquals(row.originalName, api.files.getValue("f").name)
    }
    @Test fun missingOldParentWithoutChainDoesNotGuessLocation() = runBlocking {
        val api = ready(); api.files.remove("source")
        reject { OrganizeRestore.restore(row, api) }
        assertTrue(api.writes.isEmpty())
    }
    @Test fun checkpointFailureStopsBeforeMove() = runBlocking {
        val api = ready(); api.files.remove("source")
        reject { OrganizeRestore.restore(row.copy(sourceChain = listOf("Original")), api) { error("disk full") } }
        assertFalse(api.writes.any { it.startsWith("move:") || it.startsWith("rename:") })
    }
    @Test fun renameOnlyNewLogsDetectExternalMoves() {
        val log = row.copy(sourceParentId = "source", targetParentId = "source")
        assertEquals(OrganizeRestore.State.CHANGED, OrganizeRestore.state(log, file("f", row.targetName, "elsewhere")))
    }
    @Test fun laterRenameAfterRestoreMoveIsNotOverwritten() = runBlocking {
        val api = ready()
        api.afterMove = { api.files["f"] = api.files.getValue("f").copy(name = "personal.mkv") }
        reject { OrganizeRestore.restore(row, api) }
        assertEquals(listOf("move:f/source"), api.writes)
        assertEquals("personal.mkv", api.files.getValue("f").name)
    }
    @Test fun lateOriginalNameConflictAfterMoveLeavesCheckpointForRetry() = runBlocking {
        val api = ready()
        api.afterMove = { api.files["other"] = file("other", row.originalName, "source") }
        reject { OrganizeRestore.restore(row, api) }
        assertEquals(listOf("move:f/source"), api.writes)
        assertEquals(row.targetName, api.files.getValue("f").name)
    }
    @Test fun changedIdentityOrTypeDoesNotRestore() {
        assertEquals(OrganizeRestore.State.CHANGED, OrganizeRestore.state(row, file("another", row.targetName, "target")))
        assertEquals(OrganizeRestore.State.CHANGED, OrganizeRestore.state(row, file("f", row.targetName, "target", folder=true)))
    }

}
