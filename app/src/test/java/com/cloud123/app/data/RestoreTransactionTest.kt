package com.cloud123.app.data
import org.junit.Assert.*
import org.junit.Test

class RestoreTransactionTest {
    @Test fun appliesAllSections() {
        val store=mutableMapOf("a" to 1,"b" to 2)
        RestoreTransaction.apply(listOf("a","b"),{store.getValue(it)},{k,v -> store[k]=v},mapOf("a" to 3,"b" to 4))
        assertEquals(mapOf("a" to 3,"b" to 4),store)
    }
    @Test fun rollsBackFailedSectionAndEarlierSections() {
        val store=mutableMapOf("a" to 1,"b" to 2,"c" to 3); val writes=mutableListOf<String>()
        try {
            RestoreTransaction.apply(listOf("a","b","c"),{store.getValue(it)},{k,v ->
                writes+=k;store[k]=v
                if(k=="b" && v==20) error("disk full")
            },mapOf("a" to 10,"b" to 20,"c" to 30))
            fail("must fail")
        } catch (_: IllegalStateException) { }
        assertEquals(mapOf("a" to 1,"b" to 2,"c" to 3),store)
        assertEquals(listOf("a","b","b","a"),writes)
    }
    @Test fun capturesAllSnapshotsBeforeWriting() {
        var writes=0
        try { RestoreTransaction.apply(listOf("a","b"),{if(it=="b") error("read failed") else 1},{_,_ -> writes++},mapOf("a" to 2,"b" to 2)) }
        catch(_:IllegalStateException) { }
        assertEquals(0,writes)
    }
    @Test fun reportsRollbackFailureWithoutHidingOriginalError() {
        try {
            RestoreTransaction.apply(listOf("a"),{1},{_,_ -> error("write failure")},mapOf("a" to 2))
            fail("must fail")
        } catch(e:IllegalStateException) { assertEquals("write failure",e.message);assertEquals(1,e.suppressed.size) }
    }
}
