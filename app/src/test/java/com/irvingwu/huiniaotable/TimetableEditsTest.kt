package com.irvingwu.huiniaotable

import com.irvingwu.huiniaotable.data.Course
import com.irvingwu.huiniaotable.data.EditResult
import com.irvingwu.huiniaotable.data.EditScope
import com.irvingwu.huiniaotable.data.ImportDiff
import com.irvingwu.huiniaotable.data.OccurrenceKey
import com.irvingwu.huiniaotable.data.Override
import com.irvingwu.huiniaotable.data.Rejection
import com.irvingwu.huiniaotable.data.Schedule
import com.irvingwu.huiniaotable.data.SlotRow
import com.irvingwu.huiniaotable.data.Timetable
import com.irvingwu.huiniaotable.data.TimetableEdits
import com.irvingwu.huiniaotable.data.conflictsAmong
import com.irvingwu.huiniaotable.data.withCourseIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableEditsTest {
    private val math = Course("高数", dayOfWeek = 1, startSlot = 1, endSlot = 2, weeks = (1..16).toList())
    private val english = Course("英语", dayOfWeek = 1, startSlot = 3, endSlot = 4, weeks = (1..16).toList())
    private val lab = Course("实验", dayOfWeek = 3, startSlot = 5, endSlot = 6, weeks = listOf(2, 4, 6))
    private val table = timetableOf(Schedule(courses = listOf(math, english, lab), lastTeachingWeek = 16))
    private val mathId = table.courses[0].id
    private val englishId = table.courses[1].id
    private val labId = table.courses[2].id

    private fun EditResult.ok(): Timetable = (this as? EditResult.Ok)?.timetable ?: error("expected Ok but was $this")
    private fun EditResult.rejected() = (this as EditResult.Rejected).reason

    @Test
    fun `拖到已有课的位置被拒绝 越界也被拒绝`() {
        assertEquals(Rejection.Conflict, TimetableEdits.move(table, OccurrenceKey(mathId, 1), 1, 1, 2, EditScope.ThisWeek).rejected())
        assertEquals(Rejection.OutOfBounds, TimetableEdits.move(table, OccurrenceKey(mathId, 1), 1, 2, 10, EditScope.ThisWeek).rejected())
        assertEquals(Rejection.OutOfBounds, TimetableEdits.move(table, OccurrenceKey(mathId, 1), 1, 8, 1, EditScope.ThisWeek).rejected())
        assertEquals(Rejection.NotFound, TimetableEdits.move(table, OccurrenceKey("nope", 1), 1, 2, 1, EditScope.ThisWeek).rejected())
    }

    @Test
    fun `与自身重叠的移动是允许的`() {
        // 英语 3-4 节下移一节到 4-5 节：只和自己原来的位置重叠
        val moved = TimetableEdits.move(table, OccurrenceKey(englishId, 1), 1, 1, 4, EditScope.ThisWeek).ok()
        assertEquals(4 to 5, moved.occurrencesInWeek(1).single { it.course.id == englishId }.let { it.startSlot to it.endSlot })
    }

    @Test
    fun `每周移动改的是课程本身 已单独调整过的周不受影响`() {
        val skipped = TimetableEdits.move(table, OccurrenceKey(mathId, 5), 5, 2, 7, EditScope.ThisWeek).ok()
        val series = TimetableEdits.move(skipped, OccurrenceKey(mathId, 1), 1, 4, 1, EditScope.AllWeeks).ok()
        val course = series.course(mathId)!!
        assertEquals(4 to 1, course.dayOfWeek to course.startSlot)
        assertEquals(listOf(4 to 1), series.occurrencesInWeek(3).filter { it.course.id == mathId }.map { it.day to it.startSlot })
        assertEquals(listOf(2 to 7), series.occurrencesInWeek(5).filter { it.course.id == mathId }.map { it.day to it.startSlot })
    }

    @Test
    fun `每周移动若与任何一周冲突则整体拒绝`() {
        // 实验只在 2/4/6 周的周三 5-6 节；把高数整体挪到周三 5 节会冲突
        assertEquals(Rejection.Conflict, TimetableEdits.move(table, OccurrenceKey(mathId, 1), 1, 3, 5, EditScope.AllWeeks).rejected())
        // 第 1 周仅本周移动则可以
        assertTrue(TimetableEdits.move(table, OccurrenceKey(mathId, 1), 1, 3, 5, EditScope.ThisWeek) is EditResult.Ok)
    }

    @Test
    fun `每周移动和调整节数不会悄悄扩展课表`() {
        assertEquals(Rejection.OutOfBounds, TimetableEdits.move(table, OccurrenceKey(mathId, 1), 1, 2, 10, EditScope.AllWeeks).rejected())
        assertEquals(Rejection.OutOfBounds, TimetableEdits.resize(table, OccurrenceKey(labId, 2), 7, EditScope.AllWeeks).rejected())
        assertEquals(10, table.periodCount)
    }

    @Test
    fun `调整节数 本周与每周`() {
        val thisWeek = TimetableEdits.resize(table, OccurrenceKey(labId, 2), 3, EditScope.ThisWeek).ok()
        assertEquals(Override.Moved(2, 3, 5, 3), thisWeek.overrides[OccurrenceKey(labId, 2)])
        assertEquals(6, thisWeek.occurrencesInWeek(4).single { it.course.id == labId }.endSlot)

        val all = TimetableEdits.resize(table, OccurrenceKey(labId, 2), 1, EditScope.AllWeeks).ok()
        assertEquals(5, all.course(labId)!!.endSlot)
        assertEquals(Rejection.Conflict, TimetableEdits.resize(table, OccurrenceKey(mathId, 1), 3, EditScope.ThisWeek).rejected())
        assertEquals(Rejection.OutOfBounds, TimetableEdits.resize(table, OccurrenceKey(labId, 2), 10, EditScope.ThisWeek).rejected())
    }

    @Test
    fun `复制 本周只建单周课程 每周保持原周次`() {
        val one = TimetableEdits.duplicate(table, OccurrenceKey(mathId, 3), 3, 2, 1, EditScope.ThisWeek).ok()
        val copy = one.courses.last()
        assertEquals(listOf(3), copy.weeks)
        assertTrue(copy.manual && copy.id != mathId && copy.name == "高数")
        val all = TimetableEdits.duplicate(table, OccurrenceKey(mathId, 3), 3, 2, 1, EditScope.AllWeeks).ok()
        assertEquals((1..16).toList(), all.courses.last().weeks)
        assertEquals(Rejection.Conflict, TimetableEdits.duplicate(table, OccurrenceKey(mathId, 3), 3, 1, 3, EditScope.ThisWeek).rejected())
    }

    @Test
    fun `删除课程同时清掉它的调课记录`() {
        val moved = TimetableEdits.cancel(table, listOf(OccurrenceKey(mathId, 2))).ok()
        val deleted = TimetableEdits.delete(moved, listOf(mathId)).ok()
        assertNull(deleted.course(mathId))
        assertTrue(deleted.overrides.isEmpty())
    }

    @Test
    fun `编辑周次后 去掉的周的调课记录随之删除`() {
        val moved = TimetableEdits.cancel(table, listOf(OccurrenceKey(labId, 2), OccurrenceKey(labId, 4))).ok()
        val edited = TimetableEdits.updateSeries(moved, moved.course(labId)!!.copy(weeks = listOf(4, 6))).ok()
        assertEquals(setOf(OccurrenceKey(labId, 4)), edited.overrides.keys)
    }

    @Test
    fun `编辑课程字段不影响调课记录 因为以 id 关联`() {
        val moved = TimetableEdits.move(table, OccurrenceKey(mathId, 2), 2, 5, 1, EditScope.ThisWeek).ok()
        val renamed = TimetableEdits.updateSeries(moved, moved.course(mathId)!!.copy(name = "高等数学", room = "A101")).ok()
        assertEquals("高等数学", renamed.occurrencesInWeek(2).single { it.day == 5 }.course.name)
    }

    @Test
    fun `新建课程会按需扩展节数`() {
        val added = TimetableEdits.add(table, Course("晚课", dayOfWeek = 2, startSlot = 11, endSlot = 12, weeks = listOf(1))).ok()
        assertEquals(12, added.periodCount)
        assertTrue(added.courses.last().id.isNotBlank())
        assertEquals(Rejection.OutOfBounds, TimetableEdits.add(table, Course(" ", weeks = listOf(1))).rejected())
    }

    @Test
    fun `同名课程共享颜色`() {
        val twin = TimetableEdits.add(table, math.copy(id = "", dayOfWeek = 5)).ok()
        val colored = TimetableEdits.recolor(twin, listOf(mathId), 0xFF00FF00.toInt()).ok()
        assertEquals(2, colored.courses.count { it.color == 0xFF00FF00.toInt() })
    }

    @Test
    fun `重新导入保留手动课程 颜色和未变化课程的调课`() {
        val manual = TimetableEdits.add(table, Course("自习", dayOfWeek = 6, startSlot = 1, endSlot = 2, weeks = listOf(1), manual = true)).ok()
        val moved = TimetableEdits.move(manual, OccurrenceKey(mathId, 2), 2, 5, 1, EditScope.ThisWeek).ok()
        val colored = TimetableEdits.recolor(moved, listOf(mathId), 42).ok()
        val skippedLab = TimetableEdits.cancel(colored, listOf(OccurrenceKey(labId, 2))).ok()
        // 新导入：高数不变，英语换教室（稳定 id 变了，但课程名和时间没变，仍认作同一门课），实验被删
        val fresh = Schedule(courses = listOf(math, english.copy(room = "B202", id = "")), lastTeachingWeek = 16)
        val merged = TimetableEdits.replaceImported(skippedLab, fresh)
        assertEquals(listOf("高数", "英语", "自习"), merged.courses.map { it.name })
        assertEquals(42, merged.course(mathId)!!.color)
        assertEquals("B202", merged.course(englishId)!!.room)
        assertEquals(setOf(OccurrenceKey(mathId, 2)), merged.overrides.keys)
        assertEquals(ImportDiff(added = 0, removed = 1, kept = 2, manualKept = 1),
            ImportDiff.of(skippedLab.courses, fresh.withCourseIds().courses))
    }

    @Test
    fun `节数不能少于已用到的节数`() {
        assertEquals(Rejection.OutOfBounds, TimetableEdits.setPeriodCount(table, 5).rejected())
        assertEquals(8, TimetableEdits.setPeriodCount(table, 8).ok().periodCount)
        assertEquals(20, TimetableEdits.setWeekCount(table, 20).ok().weekCount)
    }

    @Test
    fun `冲突检测只看同一天时间重叠`() {
        val clash = timetableOf(Schedule(courses = listOf(math, math.copy(name = "物理", startSlot = 2, endSlot = 3), english.copy(dayOfWeek = 2)),
            slotRows = SlotRow.DEFAULT))
        val keys = conflictsAmong(clash.occurrencesInWeek(1))
        assertEquals(2, keys.size)
        assertEquals(keys, clash.conflictsInWeek(1))
    }
}
