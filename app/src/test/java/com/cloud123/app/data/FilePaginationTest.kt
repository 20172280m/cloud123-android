package com.cloud123.app.data

import com.cloud123.app.model.FilePage
import com.cloud123.app.model.PanFile
import org.junit.Assert.*
import org.junit.Test

class FilePaginationTest {
    private fun file(id: String)=PanFile(id,id,false,1,1,0,0,false,"0","","","","",0,0,"")
    @Test fun appendsOnlyNewIdsAndPreservesExistingOrder() {
        assertEquals(listOf("1","2"),FilePagination.append(listOf(file("1")),FilePage(listOf(file("2")),true,3),2).map { it.id })
    }
    @Test fun duplicatePageCannotBeUsedAsAValidContinuation() {
        try {
            FilePagination.append(listOf(file("1"), file("2")), FilePage(listOf(file("2")), false, 1), 3)
            fail("must reject repeated page id")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsRepeatedPageIdsEmptyNonTerminalAndNonAdvancingPage() {
        for (page in listOf(
            FilePage(listOf(file("1")),false,1),
            FilePage(listOf(file("2"),file("2")),false,1),
            FilePage(emptyList(),true,3),
            FilePage(listOf(file("2")),true,2))) {
            try { FilePagination.append(listOf(file("1")),page,2);fail("must reject") } catch (_: IllegalArgumentException) { }
        }
    }
}
