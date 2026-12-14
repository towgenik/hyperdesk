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
    MasterStack("Master"),
    Grid("Grid"),
    Monocle("Monocle"),
    Floating("Floating"),
    Dwindle("Dwindle"),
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
        outerGap: Int = gap,
    ): List<Box> {
        if (count <= 0 || area.width <= 0 || area.height <= 0) return emptyList()
        val g = gap.coerceAtLeast(0)
        val o = outerGap.coerceAtLeast(0)
        val usable = Box(area.left + o, area.top + o, area.right - o, area.bottom - o)
        if (usable.width <= 0 || usable.height <= 0) return emptyList()
        return when (kind) {
            LayoutKind.Floating -> emptyList()
            LayoutKind.Monocle -> List(count) { usable }
            LayoutKind.Grid -> grid(usable, count, g)
            LayoutKind.MasterStack -> masterStack(usable, count, ratio, masterCount, g)
            LayoutKind.Dwindle -> dwindle(usable, count, g)
        }
    }

    private fun masterStack(a: Box, n: Int, ratio: Float, masters: Int, g: Int): List<Box> {
        val m = masters.coerceIn(1, n)
        val stack = n - m
        if (stack == 0) {
            val h = (a.height - g * (m - 1)) / m
            return List(m) { i -> Box(a.left, a.top + i * (h + g), a.right, a.top + i * (h + g) + h).fit(a) }
        }
        val masterWidth = ((a.width - g) * ratio.coerceIn(0.2f, 0.8f)).roundToInt()
            .coerceIn(1, (a.width - g - 1).coerceAtLeast(1))
        val stackWidth = a.width - g - masterWidth
        val masterHeight = (a.height - g * (m - 1)) / m
        val stackHeight = (a.height - g * (stack - 1)) / stack
        return buildList {
            for (i in 0 until m) {
                val top = a.top + i * (masterHeight + g)
                add(Box(a.left, top, a.left + masterWidth, top + masterHeight).fit(a))
            }
            for (j in 0 until stack) {
                val top = a.top + j * (stackHeight + g)
                add(Box(a.left + masterWidth + g, top, a.right, top + stackHeight).fit(a))
            }
        }
    }

    /** Hyprland's default: each new window splits the largest cell in half, along its longer side. */
    private fun dwindle(a: Box, n: Int, g: Int): List<Box> {
        val cells = ArrayList<Box>()
        cells.add(a)
        for (i in 1 until n) {
            // Hyprland's dwindle splits the newest window, alternating along the longer side.
            val at = cells.size - 1
            val r = cells[at]
            val (keep, fresh) = if (r.width >= r.height) {
                val w = ((r.width - g) / 2).coerceAtLeast(0)
                Box(r.left, r.top, r.left + w, r.bottom) to Box(r.left + w + g, r.top, r.right, r.bottom)
            } else {
                val h = ((r.height - g) / 2).coerceAtLeast(0)
                Box(r.left, r.top, r.right, r.top + h) to Box(r.left, r.top + h + g, r.right, r.bottom)
            }
            cells[at] = keep.fit(r)
            cells.add(fresh.fit(r))
        }
        return cells
    }

    private fun grid(a: Box, n: Int, g: Int): List<Box> {
        val cols = ceil(sqrt(n.toDouble())).toInt().coerceAtLeast(1)
        val rows = ceil(n.toDouble() / cols).toInt().coerceAtLeast(1)
        val w = ((a.width - g * (cols - 1)) / cols).coerceAtLeast(0)
        val h = ((a.height - g * (rows - 1)) / rows).coerceAtLeast(0)
        return List(n) { i ->
            val c = i % cols
            val r = i / cols
            val left = a.left + c * (w + g)
            val top = a.top + r * (h + g)
            Box(left, top, left + w, top + h).fit(a)
        }
    }

    /**
     * Where an app's content sits when its declared minimum is larger than the tile it got: the
     * minimum, centred, clipped to the tile. A dimension the tile cannot hold is the tile itself.
     */
    fun letterbox(tile: Box, minW: Int, minH: Int): Box {
        val w = minW.coerceAtMost(tile.width).coerceAtLeast(0)
        val h = minH.coerceAtMost(tile.height).coerceAtLeast(0)
        val l = tile.left + (tile.width - w) / 2
        val t = tile.top + (tile.height - h) / 2
        return Box(l, t, l + w, t + h)
    }

    /**
     * The same rect clipped to [a], so a window count or gap the area cannot hold still gives
     * non-inverted boxes inside it instead of negative sizes.
     */
    private fun Box.fit(a: Box): Box {
        val l = left.coerceIn(a.left, a.right)
        val t = top.coerceIn(a.top, a.bottom)
        return Box(l, t, right.coerceIn(l, a.right), bottom.coerceIn(t, a.bottom))
    }
}
