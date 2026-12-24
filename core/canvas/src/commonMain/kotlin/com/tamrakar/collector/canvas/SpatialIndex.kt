package com.tamrakar.collector.canvas

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow

/**
 * Hierarchical grid. Each item goes in one cell, on the level whose cell size is at least the
 * item's own size, so inserts and moves are constant time and a query looks at a handful of cells
 * per level. It has no bounds to outgrow, which suits an infinite canvas.
 */
class SpatialIndex<T : Any> {
    private data class Cell(val x: Long, val y: Long)
    private class Entry<T>(val key: T, var bounds: Rect, var level: Int, var cell: Cell)

    private val entries = HashMap<T, Entry<T>>()
    private val levels = HashMap<Int, HashMap<Cell, ArrayList<Entry<T>>>>()

    val size get() = entries.size

    fun boundsOf(key: T): Rect? = entries[key]?.bounds

    fun put(key: T, bounds: Rect) {
        val level = levelFor(bounds)
        val cell = cellFor(bounds.center, level)
        val old = entries[key]
        if (old != null) {
            old.bounds = bounds
            if (old.level == level && old.cell == cell) return
            detach(old)
            old.level = level
            old.cell = cell
            attach(old)
        } else {
            attach(Entry(key, bounds, level, cell).also { entries[key] = it })
        }
    }

    fun remove(key: T) {
        entries.remove(key)?.let(::detach)
    }

    fun clear() {
        entries.clear()
        levels.clear()
    }

    fun query(area: Rect, into: MutableCollection<T> = ArrayList()): MutableCollection<T> {
        for ((level, cells) in levels) {
            val size = 2.0.pow(level)
            // Items are at most one cell wide and filed by centre, so they reach half a cell out.
            val x0 = floor(area.left / size - .5).toLong()
            val x1 = floor(area.right / size + .5).toLong()
            val y0 = floor(area.top / size - .5).toLong()
            val y1 = floor(area.bottom / size + .5).toLong()
            val span = (x1 - x0 + 1).toDouble() * (y1 - y0 + 1).toDouble()
            if (span > cells.size) {
                for ((cell, items) in cells) {
                    if (cell.x in x0..x1 && cell.y in y0..y1) collect(items, area, into)
                }
            } else {
                for (x in x0..x1) for (y in y0..y1) cells[Cell(x, y)]?.let { collect(it, area, into) }
            }
        }
        return into
    }

    private fun collect(items: List<Entry<T>>, area: Rect, into: MutableCollection<T>) {
        for (i in items.indices) if (items[i].bounds.overlaps(area)) into += items[i].key
    }

    private fun attach(e: Entry<T>) {
        levels.getOrPut(e.level) { HashMap() }.getOrPut(e.cell) { ArrayList(2) } += e
    }

    private fun detach(e: Entry<T>) {
        val cells = levels[e.level] ?: return
        val items = cells[e.cell] ?: return
        items.remove(e)
        if (items.isEmpty()) cells.remove(e.cell)
        if (cells.isEmpty()) levels.remove(e.level)
    }

    private fun levelFor(b: Rect) = ceil(log2(max(max(b.width, b.height), MIN_SIZE))).toInt()

    private fun cellFor(p: Vec, level: Int): Cell {
        val size = 2.0.pow(level)
        return Cell(floor(p.x / size).toLong(), floor(p.y / size).toLong())
    }

    private companion object {
        const val MIN_SIZE = 1.0 / 1024
    }
}
