package com.cloud123.app.ui.files

import com.cloud123.app.model.Crumb
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderNavigationDirectionTest {
    @Test
    fun enteringFolderMovesForward() {
        assertEquals(
            FolderNavigationDirection.FORWARD,
            folderNavigationDirection(listOf(Crumb("0", "根目录")), listOf(Crumb("0", "根目录"), Crumb("1", "电影"))),
        )
    }

    @Test
    fun returningToParentOrAncestorMovesBackward() {
        val path = listOf(Crumb("0", "根目录"), Crumb("1", "电影"), Crumb("2", "动画"))
        assertEquals(FolderNavigationDirection.BACKWARD, folderNavigationDirection(path, path.dropLast(1)))
        assertEquals(FolderNavigationDirection.BACKWARD, folderNavigationDirection(path, path.take(1)))
    }

    @Test
    fun sameDepthChangesDoNotInventDirection() {
        val root = listOf(Crumb("0", "根目录"))
        assertEquals(FolderNavigationDirection.NONE, folderNavigationDirection(root, root))
    }
}
