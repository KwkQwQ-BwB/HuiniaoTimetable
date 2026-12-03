package com.irvingwu.huiniaotable.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.irvingwu.huiniaotable.data.AppState
import com.irvingwu.huiniaotable.data.Course
import com.irvingwu.huiniaotable.data.TimetableEdits
import com.irvingwu.huiniaotable.data.weekdayName
import com.irvingwu.huiniaotable.t
import com.irvingwu.huiniaotable.ui.icons.AppIcons
import com.irvingwu.huiniaotable.ui.theme.rememberCoursePalette
import com.irvingwu.huiniaotable.ui.timetable.ConfirmDialog
import com.irvingwu.huiniaotable.ui.timetable.CourseEditorSheet
import com.irvingwu.huiniaotable.ui.timetable.EditorRequest
import com.irvingwu.huiniaotable.ui.timetable.applyEdit
import com.irvingwu.huiniaotable.ui.timetable.changeSummary
import com.irvingwu.huiniaotable.ui.timetable.saveCourse
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 课程页：搜索（课程名 / 教师 / 教室）、按星期分组、手动添加与编辑、撤销全部调课。 */
@Composable
fun CoursesContent(
    state: AppState,
    onRefresh: () -> Unit,
) {
    val timetable = state.timetable
    var editor by remember { mutableStateOf<EditorRequest?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    val schedule = timetable?.schedule
    if (timetable == null || schedule == null || (schedule.courses.isEmpty() && schedule.unscheduled.isEmpty())) {
        EmptySchedulePlaceholder(hasData = false, onImport = onRefresh, onCreate = { editor = EditorRequest(blankCourse()) })
        timetable?.let { CourseEditorSheet(it, editor, onDismiss = { editor = null }, onSave = ::saveCourse) }
        return
    }
    val palette = rememberCoursePalette()
    val needle = query.trim()
    val matches = remember(schedule, needle) {
        schedule.courses.filter { c ->
            needle.isEmpty() || listOfNotNull(c.name, c.teacher, c.room, c.classLabel).any { it.contains(needle, ignoreCase = true) }
        }.sortedWith(compareBy({ it.dayOfWeek }, { it.startSlot }))
    }
    val days = remember(matches) { matches.groupBy { it.dayOfWeek }.toSortedMap() }
    val unscheduled = schedule.unscheduled.filter { needle.isEmpty() || it.name.contains(needle, ignoreCase = true) }

    LazyColumn(Modifier.fillMaxSize().testTag("courses_list"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            SearchBar(
                inputField = {
                    InputField(query = query, onQueryChange = { query = it }, onSearch = {}, expanded = false, onExpandedChange = {},
                        label = t("搜索课程、教师或教室", "Search classes, instructors, rooms"),
                        leadingIcon = { Icon(AppIcons.Search, null, Modifier.padding(start = 12.dp, end = 8.dp).size(20.dp)) },
                        modifier = Modifier.testTag("course_search"))
                },
                onExpandedChange = {},
                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
            ) {}
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(text = t("添加课程", "Add class"), onClick = { editor = EditorRequest(blankCourse(timetable.weekCount)) },
                    modifier = Modifier.weight(1f).testTag("add_course"))
                if (state.movedCourseCount > 0) {
                    Spacer(Modifier.size(8.dp))
                    TextButton(text = t("撤销全部调课", "Reset all moves"), onClick = { confirmReset = true }, modifier = Modifier.weight(1f))
                }
            }
        }
        if (matches.isEmpty() && unscheduled.isEmpty()) item {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(t("没有找到「$needle」", "Nothing matches \"$needle\""), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
        for ((day, courses) in days) {
            item(key = "day$day") {
                SmallTitle(text = weekdayName(day))
                Card(Modifier.fillMaxWidth()) {
                    courses.forEach { course ->
                        val summary = listOfNotNull(course.slotText, course.room, course.weekText, course.attribute, timetable.changeSummary(course.id)).joinToString(" · ")
                        ArrowPreference(
                            title = course.name, summary = summary,
                            startAction = {
                                Spacer(Modifier.padding(end = 10.dp).size(5.dp, 30.dp)
                                    .background(palette.forCourse(course).accent, RoundedCornerShape(3.dp)))
                            },
                            onClick = { editor = EditorRequest(course) },
                        )
                    }
                }
            }
        }
        if (unscheduled.isNotEmpty()) item(key = "unscheduled") {
            SmallTitle(text = t("无课表课程 · ${unscheduled.size} 门", "Unscheduled · ${unscheduled.size}"))
            Card(Modifier.fillMaxWidth()) {
                unscheduled.forEach { course ->
                    BasicComponent(title = course.name,
                        summary = listOfNotNull(course.teacher, course.classLabel, course.code, course.weeks, course.category, course.attribute).joinToString(" · "))
                }
            }
        }
    }

    CourseEditorSheet(timetable, editor, onDismiss = { editor = null }, onSave = ::saveCourse,
        onDelete = { course -> applyEdit(t("删除《${course.name}》", "Delete ${course.name}")) { TimetableEdits.delete(it, listOf(course.id)) } })
    ConfirmDialog(
        show = confirmReset,
        title = t("撤销全部调课？", "Reset all moves?"),
        message = t("所有课程恢复教务原始安排（停课和调课记录都会清除），可以撤销。", "Every class returns to its original slot. You can undo this."),
        confirm = t("恢复", "Reset"),
        onConfirm = { confirmReset = false; applyEdit(t("撤销全部调课", "Reset all moves")) { TimetableEdits.resetAll(it) } },
        onDismiss = { confirmReset = false },
    )
}

private fun blankCourse(weekCount: Int = 16) =
    Course(name = "", dayOfWeek = 1, startSlot = 1, endSlot = 2, weeks = (1..weekCount.coerceAtLeast(16)).toList(), manual = true)
