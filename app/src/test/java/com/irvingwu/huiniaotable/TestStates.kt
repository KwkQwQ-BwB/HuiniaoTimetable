package com.irvingwu.huiniaotable

import com.irvingwu.huiniaotable.data.AppState
import com.irvingwu.huiniaotable.data.HolidayYear
import com.irvingwu.huiniaotable.data.Library
import com.irvingwu.huiniaotable.data.OccurrenceKey
import com.irvingwu.huiniaotable.data.Override
import com.irvingwu.huiniaotable.data.Schedule
import com.irvingwu.huiniaotable.data.Timetable
import com.irvingwu.huiniaotable.data.UiPrefs
import com.irvingwu.huiniaotable.data.WeekendMode
import com.irvingwu.huiniaotable.data.withCourseIds
import java.time.LocalDate

/** 测试用：用一张课表拼出 [AppState]。 */
internal fun timetableOf(schedule: Schedule = Schedule(), termStart: LocalDate? = null, overrides: Map<OccurrenceKey, Override> = emptyMap()) =
    Timetable("t", "test", schedule.withCourseIds(), termStart, overrides)

internal fun stateOf(
    schedule: Schedule = Schedule(),
    termStart: LocalDate? = null,
    weekendMode: WeekendMode = WeekendMode.Auto,
    overrides: Map<OccurrenceKey, Override> = emptyMap(),
    currentWeek: Int = 1,
    lunchBreakSlotOverride: Int = 0,
    holidays: HolidayYear? = null,
    makeupOverrides: Map<LocalDate, Int> = emptyMap(),
) = AppState(
    library = Library(listOf(timetableOf(schedule, termStart, overrides)), "t"),
    ui = UiPrefs(weekendMode = weekendMode),
    currentWeek = currentWeek,
    lunchBreakSlotOverride = lunchBreakSlotOverride,
    holidays = holidays,
    makeupOverrides = makeupOverrides,
)
