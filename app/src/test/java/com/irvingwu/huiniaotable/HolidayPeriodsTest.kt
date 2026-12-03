package com.irvingwu.huiniaotable

import com.irvingwu.huiniaotable.data.HolidayDay
import com.irvingwu.huiniaotable.data.holidayPeriods
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** 放假段划分：合并多年数据后同名节日不能连成一个跨年区间。 */
class HolidayPeriodsTest {

    private fun off(date: String, name: String) = HolidayDay(LocalDate.parse(date), name, true)
    private fun work(date: String, name: String) = HolidayDay(LocalDate.parse(date), name, false)
    private fun range(from: String, to: String, name: String) =
        generateSequence(LocalDate.parse(from)) { it.plusDays(1) }.takeWhile { !it.isAfter(LocalDate.parse(to)) }.map { HolidayDay(it, name, true) }.toList()

    @Test
    fun `两年的春节各自成段 不会出现 2026-02-15 到 2027-02-13`() {
        // 2026 年按国务院通知 2.15-2.23 放假、2.14 和 2.28 调休上班；2027 年为测试用数据
        val days = range("2026-02-15", "2026-02-23", "春节") + work("2026-02-14", "春节") + work("2026-02-28", "春节") +
            range("2027-02-05", "2027-02-13", "春节") + work("2027-02-14", "春节")
        val periods = holidayPeriods(days)
        assertEquals(listOf(LocalDate.parse("2026-02-15") to LocalDate.parse("2026-02-23"), LocalDate.parse("2027-02-05") to LocalDate.parse("2027-02-13")),
            periods.map { it.start to it.end })
        assertEquals(listOf(9, 9), periods.map { it.offDays.size })
        assertEquals(listOf(listOf("2026-02-14", "2026-02-28"), listOf("2027-02-14")), periods.map { p -> p.makeupDays.map { it.date.toString() } })
    }

    @Test
    fun `真正跨年的元旦假期仍是一段`() {
        val periods = holidayPeriods(range("2023-12-30", "2024-01-01", "元旦") + range("2024-12-31", "2025-01-01", "元旦"))
        assertEquals(listOf(LocalDate.parse("2023-12-30") to LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31") to LocalDate.parse("2025-01-01")),
            periods.map { it.start to it.end })
    }

    @Test
    fun `只有调休没有放假日的记录单独列出`() {
        val periods = holidayPeriods(listOf(work("2026-10-10", "运动会调休")))
        assertEquals(1, periods.size)
        assertEquals(LocalDate.parse("2026-10-10"), periods.single().start)
    }
}
