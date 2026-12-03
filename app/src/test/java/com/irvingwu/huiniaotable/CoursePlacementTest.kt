package com.irvingwu.huiniaotable

import com.irvingwu.huiniaotable.data.Course
import com.irvingwu.huiniaotable.data.EditResult
import com.irvingwu.huiniaotable.data.EditScope
import com.irvingwu.huiniaotable.data.OccurrenceKey
import com.irvingwu.huiniaotable.data.Override
import com.irvingwu.huiniaotable.data.Schedule
import com.irvingwu.huiniaotable.data.Timetable
import com.irvingwu.huiniaotable.data.TimetableEdits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 调课语义（与旧版保持一致）：
 * 1. 同周调课只挪走本周这一次，其它周不变；
 * 2. 跨周调课：源周原位消失，目标周原有的课保留，新调入的也显示；
 * 3. 恢复后回到教务原始排布。
 */
class CoursePlacementTest {

    private val course = Course("大学语文", teacher = "李老师", room = "第一教学楼101", dayOfWeek = 2, startSlot = 3, endSlot = 4,
        weeks = (1..16).toList())
    private val table = timetableOf(Schedule(courses = listOf(course), lastTeachingWeek = 18))
    private val id = table.courses.single().id

    private fun Timetable.positions(week: Int) = occurrencesInWeek(week).map { it.day to it.startSlot }

    private fun EditResult.table() = (this as EditResult.Ok).timetable

    @Test
    fun `默认位置即教务排课位置`() {
        assertEquals(listOf(2 to 3), table.positions(3))
        assertTrue(table.positions(17).isEmpty())
        assertFalse(table.hasOverrides(id))
    }

    @Test
    fun `同周调课只挪走本格 不改动其它周`() {
        val moved = TimetableEdits.move(table, OccurrenceKey(id, 3), 3, 4, 3, EditScope.ThisWeek).table()
        assertEquals(listOf(4 to 3), moved.positions(3))
        assertEquals(listOf(2 to 3), moved.positions(4))
        assertTrue(moved.occurrencesInWeek(3).single().moved)
    }

    @Test
    fun `跨周调课后源周消失 目标周原有课正常保留 且显示新调入的课`() {
        val moved = TimetableEdits.move(table, OccurrenceKey(id, 3), 5, 4, 3, EditScope.ThisWeek).table()
        assertTrue("源周原位应变为空", moved.positions(3).isEmpty())
        assertEquals(listOf(2 to 3, 4 to 3), moved.positions(5))
        assertEquals(listOf(2 to 3), moved.positions(4))
        assertEquals(1, moved.changedCourseCount)
    }

    @Test
    fun `放回原位等于撤销调课 不留记录`() {
        val moved = TimetableEdits.move(table, OccurrenceKey(id, 3), 5, 4, 3, EditScope.ThisWeek).table()
        val back = TimetableEdits.move(moved, OccurrenceKey(id, 3), 3, 2, 3, EditScope.ThisWeek).table()
        assertTrue(back.overrides.isEmpty())
    }

    @Test
    fun `停课与恢复`() {
        val skipped = TimetableEdits.cancel(table, listOf(OccurrenceKey(id, 6))).table()
        assertTrue(skipped.positions(6).isEmpty())
        assertEquals(Override.Cancelled, skipped.overrides[OccurrenceKey(id, 6)])
        assertEquals(15, skipped.occurrencesOf(id).size)
        assertEquals(listOf(2 to 3), TimetableEdits.restore(skipped, OccurrenceKey(id, 6)).table().positions(6))
    }

    @Test
    fun `日期视图按调后的星期和节次取课 不受浏览周次影响`() {
        val monday = LocalDate.of(2026, 9, 7)
        val moved = TimetableEdits.move(table, OccurrenceKey(id, 1), 2, 5, 5, EditScope.ThisWeek).table()
        val state = stateOf(moved.schedule, monday, overrides = moved.overrides)
        assertTrue(state.classesOnDate(monday.minusWeeks(1).plusDays(1)).isEmpty())
        assertTrue(state.classesOnDate(monday.plusDays(1)).isEmpty())
        assertEquals(3, state.classesOnDate(monday.plusWeeks(1).plusDays(1)).single().startSlot)
        val friday = state.classesOnDate(monday.plusWeeks(1).plusDays(4)).single()
        assertEquals(5 to 5, friday.dayOfWeek to friday.startSlot)
        assertEquals(6, friday.endSlot)
    }
}
