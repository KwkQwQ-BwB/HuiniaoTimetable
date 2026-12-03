package com.irvingwu.huiniaotable.ui.timetable

import com.irvingwu.huiniaotable.data.Occurrence
import com.irvingwu.huiniaotable.data.OccurrenceKey

/** 一列（一天）里的一个课程块：[lane]/[lanes] 决定重叠课程并排时各占多宽。行号从 0 开始，[end] 不含。 */
internal data class Block(
    val occurrence: Occurrence,
    val row: Int,
    val end: Int,
    val lane: Int = 0,
    val lanes: Int = 1,
    val conflict: Boolean = false,
)

/**
 * 把一天的课次排成块：只保留可见节次内的部分；时间重叠的课程分到不同泳道并排显示，
 * 首尾相接的课程不算重叠，各自占满整列宽度。
 */
internal fun layoutDay(occurrences: List<Occurrence>, visiblePeriods: Int, conflicts: Set<OccurrenceKey> = emptySet()): List<Block> {
    val blocks = occurrences.mapNotNull { occurrence ->
        val row = occurrence.startSlot - 1
        if (row !in 0 until visiblePeriods) return@mapNotNull null
        Block(occurrence, row, occurrence.endSlot.coerceAtMost(visiblePeriods), conflict = occurrence.key in conflicts)
    }.sortedWith(compareBy({ it.row }, { it.end }, { it.occurrence.course.name }))
    return buildList {
        val group = mutableListOf<Block>()
        val ends = mutableListOf<Int>()
        fun flush() {
            addAll(group.map { it.copy(lanes = ends.size) })
            group.clear()
            ends.clear()
        }
        for (block in blocks) {
            if (ends.all { it <= block.row }) flush()
            val lane = ends.indexOfFirst { it <= block.row }.let { if (it < 0) ends.size else it }
            if (lane == ends.size) ends.add(block.end) else ends[lane] = block.end
            group.add(block.copy(lane = lane))
        }
        flush()
    }
}
