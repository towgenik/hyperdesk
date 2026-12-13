package dev.hyperdesk

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A rectangle in screen pixels. Kept free of Android types so the layout maths runs (and is tested)
 * on the JVM.
 */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/** How a workspace arranges its tiled windows. The index is what gets persisted. */
enum class LayoutKind(val label: String) {
    MasterStack("Tiling"),
    Grid("Grid"),
    Monocle("Monocle"),
    Floating("Floating"),
    ;

    companion object {
        fun of(index: Int): LayoutKind = entries[index.coerceIn(0, entries.size - 1)]
        fun next(current: LayoutKind, back: Boolean = false): LayoutKind =
            entries[(current.ordinal + if (back) -1 else 1).mod(entries.size)]
    }
}

/**
 * Pure geometry for a tiled workspace: given the area and the windows, where each window goes.
 *
 * The order matters: the first [masterCount] windows are masters (the left column in
 * [LayoutKind.MasterStack]) and the rest stack beside them. Gaps are applied around the whole area
 * and between cells, so adjacent windows never touch.
 */
object LayoutEngine {
    fun layout(
        kind: LayoutKind,
        area: Box,
        count: Int,
        ratio: Float = 0.5f,
        masterCount: Int = 1,
        gap: Int = 0,
    ): List<Box> {
        if (count <= 0 || area.width <= 0 || area.height <= 0) return emptyList()
        val g = gap.coerceAtLeast(0)
        val usable = Box(area.left + g, area.top + g, area.right - g, area.bottom - g)
        if (usable.width <= 0 || usable.height <= 0) return emptyList()
        return when (kind) {
            LayoutKind.Floating -> emptyList()
            LayoutKind.Monocle -> List(count) { usable }
            LayoutKind.Grid -> grid(usable, count, g)
            LayoutKind.MasterStack -> masterStack(usable, count, ratio, masterCount, g)
        }
    }

    private fun masterStack(a: Box, n: Int, ratio: Float, masters: Int, g: Int): List<Box> {
        val m = masters.coerceIn(1, n)
        val stack = n - m
        if (stack == 0) {
            val h = (a.height - g * (m - 1)) / m
            return List(m) { i -> Box(a.left, a.top + i * (h + g), a.right, a.top + i * (h + g) + h) }
        }
        val masterWidth = ((a.width - g) * ratio.coerceIn(0.2f, 0.8f)).roundToInt().coerceIn(1, a.width - g - 1)
        val stackWidth = a.width - g - masterWidth
        val masterHeight = (a.height - g * (m - 1)) / m
        val stackHeight = (a.height - g * (stack - 1)) / stack
        return buildList {
            for (i in 0 until m) {
                val top = a.top + i * (masterHeight + g)
                add(Box(a.left, top, a.left + masterWidth, top + masterHeight))
            }
            for (j in 0 until stack) {
                val top = a.top + j * (stackHeight + g)
                add(Box(a.left + masterWidth + g, top, a.right, top + stackHeight))
            }
        }
    }

    private fun grid(a: Box, n: Int, g: Int): List<Box> {
        val cols = ceil(sqrt(n.toDouble())).toInt().coerceAtLeast(1)
        val rows = ceil(n.toDouble() / cols).toInt().coerceAtLeast(1)
        val w = (a.width - g * (cols - 1)) / cols
        val h = (a.height - g * (rows - 1)) / rows
        return List(n) { i ->
            val c = i % cols
            val r = i / cols
            val left = a.left + c * (w + g)
            val top = a.top + r * (h + g)
            Box(left, top, left + w, top + h)
        }
    }
}
