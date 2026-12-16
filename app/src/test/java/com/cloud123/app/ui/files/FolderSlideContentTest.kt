package com.cloud123.app.ui.files

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderSlideContentTest {
    @Test fun initialDisplayAndSameFolderUpdatesDoNotAnimate() {
        FolderNavigationDirection.entries.forEach { direction ->
            assertEquals(0f, folderSlideStart("1", "1", direction), 0f)
        }
    }

    @Test fun enteringAndReturningUseOppositeFullWidthSlide() {
        assertEquals(1f, folderSlideStart("0", "1", FolderNavigationDirection.FORWARD), 0f)
        assertEquals(-1f, folderSlideStart("1", "0", FolderNavigationDirection.BACKWARD), 0f)
    }

    @Test fun nonNavigationChangesDoNotInventAnimation() {
        assertEquals(0f, folderSlideStart("0", "1", FolderNavigationDirection.NONE), 0f)
    }
}
