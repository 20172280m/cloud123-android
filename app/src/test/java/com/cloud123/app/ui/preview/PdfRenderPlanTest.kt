package com.cloud123.app.ui.preview

import org.junit.Assert.*
import org.junit.Test

class PdfRenderPlanTest {
    @Test fun clampsLongWideAndExtremePagesWithoutOverflow() {
        for ((width, height) in listOf(595 to 842, 1 to Int.MAX_VALUE, Int.MAX_VALUE to 1, Int.MAX_VALUE to Int.MAX_VALUE)) {
            val size = PdfRenderPlan.size(width, height)
            assertTrue(size.width in 1..1080)
            assertTrue(size.height in 1..2048)
            assertTrue(size.bytes <= PdfRenderPlan.MAX_PIXELS_PER_PAGE * 4)
        }
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsZeroSizedPage() { PdfRenderPlan.size(0, 100) }
}
