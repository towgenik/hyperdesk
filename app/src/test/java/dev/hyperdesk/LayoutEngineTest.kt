package dev.hyperdesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutEngineTest {
    private val area = Box(0, 0, 1920, 1080)

    private fun assertInside(boxes: List<Box>, a: Box) {
        for (b in boxes) {
            assertTrue("$b inside $a", b.left >= a.left && b.top >= a.top && b.right <= a.right && b.bottom <= a.bottom)
            assertTrue("$b has area", b.width > 0 && b.height > 0)
        }
    }

    private fun assertNoOverlap(boxes: List<Box>) {
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
            val a = boxes[i]
            val b = boxes[j]
            val overlapW = minOf(a.right, b.right) - maxOf(a.left, b.left)
            val overlapH = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
            assertTrue("$a and $b overlap", overlapW <= 0 || overlapH <= 0)
        }
    }

    @Test fun nothingForNoWindows() {
        assertEquals(emptyList<Box>(), LayoutEngine.layout(LayoutKind.MasterStack, area, 0))
    }

    @Test fun oneWindowFillsTheUsableArea() {
        val boxes = LayoutEngine.layout(LayoutKind.MasterStack, area, 1, gap = 8)
        assertEquals(listOf(Box(8, 8, 1912, 1072)), boxes)
    }

    @Test fun twoWindowsAreSideBySide() {
        val boxes = LayoutEngine.layout(LayoutKind.MasterStack, area, 2, ratio = 0.5f, gap = 0)
        assertEquals(2, boxes.size)
        assertEquals(Box(0, 0, 960, 1080), boxes[0])
        assertEquals(Box(960, 0, 1920, 1080), boxes[1])
    }

    @Test fun masterStackKeepsMastersInAColumn() {
        val boxes = LayoutEngine.layout(LayoutKind.MasterStack, area, 4, ratio = 0.5f, masterCount = 2, gap = 4)
        assertEquals(4, boxes.size)
        assertEquals(boxes[0].left, boxes[1].left)
        assertEquals(boxes[0].top, boxes[2].top)
        assertEquals(boxes[0].left, boxes[2].left - boxes[0].width - 4)
        assertInside(boxes, area)
        assertNoOverlap(boxes)
    }

    @Test fun ratioMovesTheSplit() {
        val narrow = LayoutEngine.layout(LayoutKind.MasterStack, area, 2, ratio = 0.3f)
        val wide = LayoutEngine.layout(LayoutKind.MasterStack, area, 2, ratio = 0.7f)
        assertTrue(narrow[0].width < wide[0].width)
    }

    @Test fun ratioIsClampedForExtremes() {
        val tiny = LayoutEngine.layout(LayoutKind.MasterStack, area, 2, ratio = -3f)
        val huge = LayoutEngine.layout(LayoutKind.MasterStack, area, 2, ratio = 9f)
        assertTrue(tiny[0].width >= area.width / 5 - 1)
        assertTrue(huge[0].width <= area.width * 4 / 5 + 1)
    }

    @Test fun gapsSeparateEverything() {
        val boxes = LayoutEngine.layout(LayoutKind.MasterStack, area, 3, gap = 10)
        assertInside(boxes, area)
        assertNoOverlap(boxes)
        boxes.forEach { assertTrue(it.left >= 10 && it.top >= 10 && it.right <= 1910 && it.bottom <= 1070) }
    }

    @Test fun gridIsSquareish() {
        assertEquals(4, LayoutEngine.layout(LayoutKind.Grid, area, 4).size)
        val nine = LayoutEngine.layout(LayoutKind.Grid, area, 9, gap = 4)
        assertEquals(9, nine.size)
        assertInside(nine, area)
        assertNoOverlap(nine)
        // 3x3: the first and the last share neither row nor column.
        assertTrue(nine[0].left < nine[8].left && nine[0].top < nine[8].top)
    }

    @Test fun monocleGivesEveryoneTheWholeArea() {
        val boxes = LayoutEngine.layout(LayoutKind.Monocle, area, 3)
        assertEquals(List(3) { area }, boxes)
    }

    @Test fun floatingHasNoLayout() {
        assertEquals(emptyList<Box>(), LayoutEngine.layout(LayoutKind.Floating, area, 3))
    }

    @Test fun moreWindowsThanPixelsStillReturnsRects() {
        val boxes = LayoutEngine.layout(LayoutKind.MasterStack, Box(0, 0, 120, 80), 12, gap = 2)
        assertEquals(12, boxes.size)
        boxes.forEach { assertTrue(it.width >= 0 && it.height >= 0) }
    }

    @Test fun dwindleHalvesTheLargestCell() {
        val boxes = LayoutEngine.layout(LayoutKind.Dwindle, area, 4, gap = 0)
        assertEquals(4, boxes.size)
        assertInside(boxes, area)
        assertNoOverlap(boxes)
        // 1920x1080: split vertically, then the new right half horizontally, then that new
        // bottom-right cell vertically again - the dwindle spiral.
        assertEquals(Box(0, 0, 960, 1080), boxes[0])
        assertEquals(Box(960, 0, 1920, 540), boxes[1])
        assertEquals(Box(960, 540, 1440, 1080), boxes[2])
        assertEquals(Box(1440, 540, 1920, 1080), boxes[3])
    }

    @Test fun dwindleWithGapsStaysInside() {
        val boxes = LayoutEngine.layout(LayoutKind.Dwindle, area, 6, gap = 5, outerGap = 10)
        assertEquals(6, boxes.size)
        assertInside(boxes, area)
        assertNoOverlap(boxes)
        boxes.forEach { assertTrue(it.left >= 10 && it.top >= 10 && it.right <= 1910 && it.bottom <= 1070) }
    }

    @Test fun outerGapIsIndependentOfInnerGap() {
        val boxes = LayoutEngine.layout(LayoutKind.MasterStack, area, 2, gap = 0, outerGap = 20)
        assertEquals(Box(20, 20, 960, 1060), boxes[0])
        assertEquals(Box(960, 20, 1900, 1060), boxes[1])
    }

    @Test fun tinyAreaGivesNothingInsteadOfNegativeSizes() {
        assertEquals(emptyList<Box>(), LayoutEngine.layout(LayoutKind.MasterStack, Box(0, 0, 4, 4), 3, gap = 6))
    }
}
