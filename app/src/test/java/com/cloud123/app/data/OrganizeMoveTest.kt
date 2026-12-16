package com.cloud123.app.data

import com.cloud123.app.core.OrganizeHistoryStore
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OrganizeMoveTest {
    private val original = PanFile("1","old.mkv",false,1,1,0,0,false,"p","","","","",0,0,"")
    private inner class Fake : OrganizeRestore.Gateway {
        var file = original
        var rows = emptyList<PanFile>()
        val actions = mutableListOf<String>()
        var afterMove: (() -> Unit)? = null
        override suspend fun info(id:String) = file
        override suspend fun list(parent:String) = rows
        override suspend fun recover(id:String) { error("unused") }
        override suspend fun mkdir(parent:String,name:String):String { error("unused") }
        override suspend fun move(id:String,parent:String) { actions += "move"; file=file.copy(parentId=parent); afterMove?.invoke() }
        override suspend fun rename(id:String,name:String) { actions += "rename"; file=file.copy(name=name) }
    }
    private suspend fun reject(action: suspend () -> Unit) { try { action(); fail("must reject") } catch (_: Exception) { } }
    @Test fun journalsBeforeMoveAndRename()=runBlocking {
        val api=Fake();var row:OrganizeHistoryStore.Row?=null
        OrganizeMove.apply(original,"q","new.mkv",api,listOf("source")) { assertTrue(api.actions.isEmpty());row=it }
        assertEquals(listOf("move","rename"),api.actions)
        assertEquals("p",row!!.sourceParentId);assertEquals("q",row!!.targetParentId)
    }
    @Test fun rejectsChangedSourceAndIntermediateNameConflict()=runBlocking {
        val api=Fake();api.file=original.copy(name="personal.mkv")
        reject { OrganizeMove.apply(original,"q","new.mkv",api,emptyList()) { fail("journal") } }
        api.file=original;api.rows=listOf(original.copy(id="other",parentId="q"))
        reject { OrganizeMove.apply(original,"q","new.mkv",api,emptyList()) { fail("journal") } }
        assertTrue(api.actions.isEmpty())
    }
    @Test fun refusesToMoveFileReplacedAfterScanEvenIfIdNameAndParentMatch()=runBlocking {
        val api=Fake();var checkpointed=false
        api.file=original.copy(size=2, etag="replacement-etag")
        reject { OrganizeMove.apply(original,"q","new.mkv",api,emptyList()) { checkpointed=true } }
        assertFalse(checkpointed)
        assertTrue(api.actions.isEmpty())

        api.file=original.copy(modifiedAt=123)
        reject { OrganizeMove.apply(original,"q","new.mkv",api,emptyList()) { checkpointed=true } }
        assertFalse(checkpointed)
        assertTrue(api.actions.isEmpty())
    }
    @Test fun failedCheckpointNeverMovesAndExternalChangeAfterMoveNeverRenames()=runBlocking {
        val api=Fake()
        reject { OrganizeMove.apply(original,"q","new.mkv",api,emptyList()) { error("disk") } }
        assertTrue(api.actions.isEmpty())
        api.afterMove={ api.file=api.file.copy(name="personal.mkv") }
        reject { OrganizeMove.apply(original,"q","new.mkv",api,emptyList()) { } }
        assertEquals(listOf("move"),api.actions)
    }
    @Test fun lostMoveReplyKeepsCheckpointAndDoesNotAttemptRename()=runBlocking {
        val api=Fake();var journaled=false
        api.afterMove={ throw java.io.IOException("reply lost") }
        reject { OrganizeMove.apply(original,"q","new.mkv",api,emptyList()) { journaled=true } }
        assertTrue(journaled)
        assertEquals("q",api.file.parentId)
        assertEquals(listOf("move"),api.actions)
    }
    @Test fun lateTargetConflictStopsAfterMoveWithoutDeletingAnything()=runBlocking {
        val api=Fake()
        api.afterMove={ api.rows=listOf(original.copy(id="other",name="new.mkv",parentId="q")) }
        reject { OrganizeMove.apply(original,"q","new.mkv",api,emptyList()) { } }
        assertEquals(listOf("move"),api.actions)
        assertEquals("old.mkv",api.file.name)
    }
    @Test fun alreadyInPlaceDoesNotWriteOrCreateHistory()=runBlocking {
        val api=Fake()
        assertFalse(OrganizeMove.apply(original,"p","old.mkv",api,emptyList()) { fail("no journal") })
        assertTrue(api.actions.isEmpty())
    }

}
