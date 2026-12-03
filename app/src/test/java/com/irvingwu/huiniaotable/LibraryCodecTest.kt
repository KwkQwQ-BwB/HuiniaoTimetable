package com.irvingwu.huiniaotable

import com.irvingwu.huiniaotable.data.Course
import com.irvingwu.huiniaotable.data.Library
import com.irvingwu.huiniaotable.data.LibraryCodec
import com.irvingwu.huiniaotable.data.OccurrenceKey
import com.irvingwu.huiniaotable.data.Override
import com.irvingwu.huiniaotable.data.ParseException
import com.irvingwu.huiniaotable.data.Schedule
import com.irvingwu.huiniaotable.data.UiPrefs
import com.irvingwu.huiniaotable.data.stableCourseId
import com.irvingwu.huiniaotable.data.withCourseIds
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LibraryCodecTest {
    private val course = Course("大学语文", teacher = "李老师", room = "101", dayOfWeek = 2, startSlot = 3, endSlot = 4, weeks = (1..16).toList())
    private val monday = LocalDate.of(2026, 9, 7)

    @Test
    fun `课表库编解码往返不丢信息`() {
        val table = timetableOf(Schedule(term = "2026-1", termLabel = "2026 秋", courses = listOf(course.copy(color = 7, note = "带计算器")),
            lastTeachingWeek = 16), monday)
        val id = table.courses.single().id
        val withOverrides = table.copy(overrides = mapOf(OccurrenceKey(id, 3) to Override.Moved(5, 4, 1, 2), OccurrenceKey(id, 4) to Override.Cancelled))
        val settings = UiPrefs(showTeacher = true).toJson()
        val (decoded, decodedSettings) = LibraryCodec.decode(LibraryCodec.encode(Library(listOf(withOverrides), "t"), settings))
        val back = decoded.active!!
        assertEquals(withOverrides.overrides, back.overrides)
        assertEquals(monday, back.termStart)
        assertEquals(withOverrides.courses, back.courses)
        assertEquals("2026 秋", back.schedule.termLabel)
        assertEquals(true, UiPrefs.fromJson(decodedSettings).showTeacher)
    }

    @Test
    fun `旧版三种调课格式都能迁移`() {
        val schedule = Schedule(courses = listOf(course), lastTeachingWeek = 16)
        val key = course.key
        val placements = JSONObject()
            .put("2#$key", 0)            // 停课
            .put("3#$key", 402)          // 同周：周四第 3 行 → 第 3 节
            .put("5#$key", 70501)        // 跨周：第 7 周周五第 2 行 → 第 2 节
            .put("6#$key", 60202)        // 等于原位：不产生记录
            .put("9#nosuchcourse", 402)  // 课程已不存在：丢弃
        val library = LibraryCodec.migrateLegacy(schedule.toJson().toString(), placements.toString(), monday, "我的课表")!!
        val table = library.active!!
        val id = table.courses.single().id
        assertEquals(stableCourseId(key), id)
        assertEquals(monday, table.termStart)
        assertEquals(
            mapOf(
                OccurrenceKey(id, 2) to Override.Cancelled,
                OccurrenceKey(id, 3) to Override.Moved(3, 4, 3, 2),
                OccurrenceKey(id, 5) to Override.Moved(7, 5, 2, 2),
            ),
            table.overrides,
        )
        assertTrue(table.occurrencesInWeek(2).isEmpty())
        assertEquals(listOf(2 to 3, 5 to 2), table.occurrencesInWeek(7).map { it.day to it.startSlot })
    }

    @Test
    fun `没有旧数据时不迁移 旧数据损坏时也不崩溃`() {
        assertNull(LibraryCodec.migrateLegacy(null, null, null, "x"))
        assertNull(LibraryCodec.migrateLegacy("{not json", null, null, "x"))
        val library = LibraryCodec.migrateLegacy(Schedule(courses = listOf(course)).toJson().toString(), "garbage", null, "x")!!
        assertTrue(library.active!!.overrides.isEmpty())
    }

    @Test
    fun `备份校验 拒绝非本应用文件 未来版本 和空文件`() {
        assertThrows(ParseException::class.java) { LibraryCodec.decode("hello") }
        assertThrows(ParseException::class.java) { LibraryCodec.decode("""{"format":"other","timetables":[]}""") }
        assertThrows(ParseException::class.java) { LibraryCodec.decode("""{"format":"huiniao-timetables","version":99,"timetables":[{}]}""") }
        assertThrows(ParseException::class.java) { LibraryCodec.decode("""{"format":"huiniao-timetables","version":2,"timetables":[]}""") }
    }

    @Test
    fun `备份中越界或伪造的数据被清洗`() {
        val text = """{"format":"huiniao-timetables","version":2,"activeId":"missing","timetables":[{"id":"a","name":"","schedule":{
            "courses":[{"name":"好课","day":2,"startSlot":1,"endSlot":99,"weeks":[1,2,999]},{"name":"坏课","day":9,"startSlot":1,"endSlot":2},
                       {"name":"","day":1,"startSlot":1,"endSlot":1}]},
            "overrides":[{"course":"ghost","origin":1,"cancelled":true},{"course":"X","origin":1,"week":1,"day":8,"start":1,"span":1}]}]}"""
        val library = LibraryCodec.decode(text).first
        val table = library.active!!
        assertEquals("a", library.activeId)
        assertEquals(listOf("好课"), table.courses.map { it.name })
        assertEquals(30, table.courses.single().endSlot)
        assertEquals(listOf(1, 2), table.courses.single().weeks)
        assertTrue(table.overrides.isEmpty())
        assertEquals("Timetable", table.name)
    }

    @Test
    fun `稳定 id 同样数据得到同样 id 不同数据得到不同 id 重复数据仍唯一`() {
        val a = Schedule(courses = listOf(course, course, course.copy(room = "102"))).withCourseIds().courses.map { it.id }
        val b = Schedule(courses = listOf(course)).withCourseIds().courses.map { it.id }
        assertEquals(a.first(), b.first())
        assertEquals(3, a.toSet().size)
        assertNotEquals(a[0], a[2])
    }
}
