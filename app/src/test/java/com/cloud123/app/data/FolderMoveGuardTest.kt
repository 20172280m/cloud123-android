package com.cloud123.app.data

import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FolderMoveGuardTest {
    private fun folder(id: String, parent: String) = PanFile(id,id,true,0,0,0,0,false,parent,"","","","",0,0,"")
    private suspend fun reject(action: suspend () -> Unit) { try { action(); fail("must reject") } catch (_: IllegalArgumentException) { } catch (_: IllegalStateException) { } }
    @Test fun rejectsSelfAndNestedDestinationBeforeAnyWrites() = runBlocking {
        val nodes=mapOf("child" to folder("child","source"), "source" to folder("source","0"))
        reject { FolderMoveGuard.check("source","source") { error("must not query self") } }
        reject { FolderMoveGuard.check("source","child") { nodes[it] } }
    }
    @Test fun allowsOtherBranchAndRoot() = runBlocking {
        val nodes=mapOf("target" to folder("target","parent"), "parent" to folder("parent","0"))
        FolderMoveGuard.check("source","target") { nodes[it] }
        FolderMoveGuard.check("source","0") { error("root must not query") }
    }
    @Test fun rejectsMissingLoopWrongIdentityAndTrashedAncestor() = runBlocking {
        reject { FolderMoveGuard.check("source","missing") { null } }
        reject { FolderMoveGuard.check("source","target") { folder(it,it) } }
        reject { FolderMoveGuard.check("source","target") { folder("different","0") } }
        reject { FolderMoveGuard.check("source","target") { folder(it,"0").copy(trashed=true) } }
    }
    @Test fun cancellationPropagates() = runBlocking {
        try { FolderMoveGuard.check("source","target") { throw CancellationException("stop") }; fail("must cancel") }
        catch (_: CancellationException) { }
    }
}
