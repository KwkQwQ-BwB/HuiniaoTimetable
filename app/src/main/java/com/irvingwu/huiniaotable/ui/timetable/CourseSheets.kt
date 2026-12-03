package com.irvingwu.huiniaotable.ui.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irvingwu.huiniaotable.data.AppState
import com.irvingwu.huiniaotable.data.ClassTimes
import com.irvingwu.huiniaotable.data.Course
import com.irvingwu.huiniaotable.data.Occurrence
import com.irvingwu.huiniaotable.data.OccurrenceKey
import com.irvingwu.huiniaotable.data.Override
import com.irvingwu.huiniaotable.data.Timetable
import com.irvingwu.huiniaotable.data.TimetableEdits
import com.irvingwu.huiniaotable.data.cleanClassLabel
import com.irvingwu.huiniaotable.data.formatWeeks
import com.irvingwu.huiniaotable.data.weekdayName
import com.irvingwu.huiniaotable.data.weekdayShortName
import com.irvingwu.huiniaotable.t
import com.irvingwu.huiniaotable.ui.PreferenceIcon
import com.irvingwu.huiniaotable.ui.icons.AppIcons
import com.irvingwu.huiniaotable.ui.theme.COURSE_COLOR_CHOICES
import com.irvingwu.huiniaotable.ui.theme.LocalUiPrefs
import com.irvingwu.huiniaotable.ui.theme.rememberCoursePalette
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog

/** 课程详情里可执行的操作。 */
internal sealed interface DetailAction {
    data class Edit(val course: Course) : DetailAction
    data class MoveTo(val key: OccurrenceKey) : DetailAction
    data class CopyTo(val key: OccurrenceKey) : DetailAction
    data class Skip(val key: OccurrenceKey) : DetailAction
    data class Restore(val key: OccurrenceKey) : DetailAction
    data class ResetCourse(val courseId: String) : DetailAction
    data class Delete(val courseId: String) : DetailAction
    data class Recolor(val courseId: String, val color: Int?) : DetailAction
}

/** 一次课的详情：信息、颜色、以及「仅本次」与「整门课」的操作。 */
@Composable
internal fun OccurrenceDetailSheet(
    state: AppState,
    occurrence: Occurrence?,
    onDismiss: () -> Unit,
    onAction: (DetailAction) -> Unit,
) {
    val timetable = state.timetable
    var visible by remember(occurrence?.key) { mutableStateOf(occurrence != null) }
    var pendingAction by remember(occurrence?.key) { mutableStateOf<DetailAction?>(null) }
    var confirmDelete by remember(occurrence?.key) { mutableStateOf(false) }
    if (occurrence == null || timetable == null) return
    val course = timetable.course(occurrence.course.id) ?: occurrence.course
    val override = timetable.overrides[occurrence.key]
    // 数据操作立即执行（不依赖收起动画）；需要打开新界面的操作等面板收起后再进行
    fun act(action: DetailAction) {
        if (action is DetailAction.Edit || action is DetailAction.MoveTo || action is DetailAction.CopyTo) pendingAction = action else onAction(action)
        visible = false
    }

    WindowBottomSheet(
        show = visible,
        title = course.name,
        onDismissRequest = { visible = false },
        onDismissFinished = { pendingAction?.let(onAction); onDismiss() },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("course_detail"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val time = ClassTimes.timeTextFor(occurrence.startSlot, occurrence.endSlot, state.schemeFor(course))
            Text(listOfNotNull(t("第${occurrence.week}周", "Week ${occurrence.week}"), weekdayName(occurrence.day),
                t("第${occurrence.startSlot}-${occurrence.endSlot}节", "Periods ${occurrence.startSlot}–${occurrence.endSlot}"),
                time.ifBlank { null }).joinToString(" · "), fontWeight = FontWeight.Medium)
            if (occurrence.moved) Text(
                t("本次已调整，原为第${occurrence.originWeek}周${weekdayName(course.dayOfWeek)}第${course.startSlot}-${course.endSlot}节",
                    "Rescheduled from week ${occurrence.originWeek}, ${weekdayName(course.dayOfWeek)} periods ${course.startSlot}–${course.endSlot}"),
                color = MiuixTheme.colorScheme.primary, fontSize = 13.sp,
            )
            Text(course.weekText, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
            course.room?.let { BasicComponent(startAction = { PreferenceIcon(AppIcons.LocationOn) }, title = t("教室", "Room"), summary = it) }
            course.teacher?.let { BasicComponent(startAction = { PreferenceIcon(AppIcons.Person) }, title = t("教师", "Instructor"), summary = it) }
            course.classLabel?.let { BasicComponent(startAction = { PreferenceIcon(AppIcons.Groups) }, title = t("教学班", "Class group"), summary = it.cleanClassLabel()) }
            course.attribute?.let { BasicComponent(startAction = { PreferenceIcon(AppIcons.Class) }, title = t("课程属性", "Course type"), summary = it) }
            course.note?.let { BasicComponent(startAction = { PreferenceIcon(AppIcons.EventNote) }, title = t("备注", "Note"), summary = it) }
            BasicComponent(startAction = { PreferenceIcon(AppIcons.Schedule) }, title = t("作息方案", "Period schedule"), summary = state.schemeFor(course).fullLabel)

            ColorChoices(course.color, onPick = { onAction(DetailAction.Recolor(course.id, it)) })

            Text(t("本次", "This class"), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(top = 6.dp))
            ActionRow {
                SheetAction(t("调到…", "Move…"), Modifier.weight(1f)) { act(DetailAction.MoveTo(occurrence.key)) }
                if (override != null) SheetAction(t("恢复原位", "Restore"), Modifier.weight(1f)) { act(DetailAction.Restore(occurrence.key)) }
                else SheetAction(t("本周停课", "Skip week"), Modifier.weight(1f)) { act(DetailAction.Skip(occurrence.key)) }
            }
            Text(t("整门课", "Whole course"), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            ActionRow {
                SheetAction(t("编辑", "Edit"), Modifier.weight(1f), primary = true) { act(DetailAction.Edit(course)) }
                SheetAction(t("复制到…", "Copy…"), Modifier.weight(1f)) { act(DetailAction.CopyTo(occurrence.key)) }
            }
            ActionRow {
                if (timetable.hasOverrides(course.id)) SheetAction(t("撤销全部调课", "Reset moves"), Modifier.weight(1f)) { act(DetailAction.ResetCourse(course.id)) }
                SheetAction(t("删除课程", "Delete"), Modifier.weight(1f), danger = true) { confirmDelete = true }
            }
            Spacer(Modifier.size(8.dp))
        }
    }
    ConfirmDialog(
        show = confirmDelete,
        title = t("删除「${course.name}」？", "Delete \"${course.name}\"?"),
        message = t("这门课在所有周的安排都会删除，可以撤销。", "All weeks of this class will be removed. You can undo this."),
        confirm = t("删除", "Delete"),
        onConfirm = { confirmDelete = false; act(DetailAction.Delete(course.id)) },
        onDismiss = { confirmDelete = false },
    )
}

@Composable
private fun ActionRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun SheetAction(text: String, modifier: Modifier, primary: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    TextButton(
        text = text, onClick = onClick, modifier = modifier,
        colors = when {
            primary -> ButtonDefaults.textButtonColorsPrimary()
            danger -> ButtonDefaults.textButtonColors(textColor = MiuixTheme.colorScheme.error)
            else -> ButtonDefaults.textButtonColors()
        },
    )
}

/** 课程颜色：自动（按课程名）+ 12 个色相。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorChoices(current: Int?, onPick: (Int?) -> Unit) {
    val palette = rememberCoursePalette()
    val colors = MiuixTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        Swatch(colors.surfaceContainerHigh, current == null, t("自动配色", "Automatic colour"), onClick = { onPick(null) }) {
            Text("A", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.onSurfaceContainer)
        }
        COURSE_COLOR_CHOICES.forEachIndexed { index, argb ->
            val tone = palette.forCourse(Course("", color = argb))
            Swatch(tone.container, current == argb, t("颜色 ${index + 1}", "Colour ${index + 1}"), ring = tone.accent, onClick = { onPick(argb) })
        }
    }
}

@Composable
internal fun Swatch(fill: Color, selected: Boolean, label: String, ring: Color = fill, onClick: () -> Unit, content: @Composable () -> Unit = {}) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(fill)
            .border(if (selected) 3.dp else 1.dp, if (selected) colors.primary else ring.copy(alpha = .5f), CircleShape)
            .clickable(role = Role.RadioButton, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
internal fun ConfirmDialog(show: Boolean, title: String, message: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    WindowDialog(show = show, title = title, summary = message, onDismissRequest = onDismiss) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(text = t("取消", "Cancel"), onClick = onDismiss, modifier = Modifier.weight(1f))
            TextButton(text = confirm, onClick = onConfirm, modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
        }
    }
}

/** 编辑器要编辑的课程：[course.id] 为空表示新建。 */
internal data class EditorRequest(val course: Course)

/**
 * 课程编辑器：新建与编辑共用。修改的是整门课（所有未单独调整过的周）。
 * 必填：课程名、至少一个教学周；时间冲突只提示，不阻止保存（真实课表里确实存在冲突课）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CourseEditorSheet(
    timetable: Timetable,
    request: EditorRequest?,
    onDismiss: () -> Unit,
    onSave: (Course) -> Unit,
    onDelete: ((Course) -> Unit)? = null,
) {
    var visible by remember(request) { mutableStateOf(request != null) }
    var confirmDelete by remember(request) { mutableStateOf(false) }
    if (request == null) return
    val original = request.course
    val isNew = original.id.isBlank()
    val weekCount = maxOf(timetable.weekCount, original.weeks.maxOrNull() ?: 0, 16)
    var name by rememberSaveable(request) { mutableStateOf(original.name) }
    var room by rememberSaveable(request) { mutableStateOf(original.room.orEmpty()) }
    var teacher by rememberSaveable(request) { mutableStateOf(original.teacher.orEmpty()) }
    var note by rememberSaveable(request) { mutableStateOf(original.note.orEmpty()) }
    var attribute by rememberSaveable(request) { mutableStateOf(original.attribute.orEmpty()) }
    var day by rememberSaveable(request) { mutableIntStateOf(original.dayOfWeek) }
    var start by rememberSaveable(request) { mutableIntStateOf(original.startSlot) }
    var end by rememberSaveable(request) { mutableIntStateOf(original.endSlot) }
    var weeks by rememberSaveable(request) { mutableStateOf(original.weeks.ifEmpty { (1..weekCount).toList() }.toSet().toList()) }
    var color by rememberSaveable(request) { mutableStateOf(original.color) }
    val periods = maxOf(timetable.periodCount, end)

    val draft = original.copy(name = name.trim(), room = room.trim().ifBlank { null }, teacher = teacher.trim().ifBlank { null },
        note = note.trim().ifBlank { null }, attribute = attribute.trim().ifBlank { null }, dayOfWeek = day, startSlot = start, endSlot = end, rowIndex = start - 1,
        weeks = weeks.sorted(), color = color, manual = original.manual || isNew)
    val error = when {
        name.isBlank() -> t("请填写课程名", "Enter a class name")
        weeks.isEmpty() -> t("至少选择一个教学周", "Choose at least one week")
        else -> null
    }
    val conflictWeeks = remember(draft, timetable) {
        draft.weeks.filter { week ->
            val own = timetable.occurrencesInWeek(week).filter { it.course.id == original.id && !it.moved }.mapTo(HashSet()) { it.key }
            TimetableEdits.fits(timetable, week, day, start, end - start + 1, own) == com.irvingwu.huiniaotable.data.Rejection.Conflict
        }
    }

    WindowBottomSheet(
        show = visible,
        title = if (isNew) t("新建课程", "New class") else t("编辑课程", "Edit class"),
        onDismissRequest = { visible = false },
        onDismissFinished = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState()).testTag("course_editor"),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(value = name, onValueChange = { name = it.take(80) }, label = t("课程名", "Class name"), singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("editor_name"))
            TextField(value = room, onValueChange = { room = it.take(80) }, label = t("教室", "Room"), singleLine = true, modifier = Modifier.fillMaxWidth())
            TextField(value = teacher, onValueChange = { teacher = it.take(80) }, label = t("教师", "Instructor"), singleLine = true, modifier = Modifier.fillMaxWidth())
            TextField(value = attribute, onValueChange = { attribute = it.take(20) }, label = t("课程属性（如必修、选修）", "Course type (e.g. required)"), singleLine = true, modifier = Modifier.fillMaxWidth())

            Label(t("星期", "Day"))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..7).forEach { d -> Chip(weekdayShortName(d), d == day, Modifier.weight(1f)) { day = d } }
            }
            Label(t("节次", "Periods"))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stepper(t("开始", "From"), start, 1..periods) { start = it; if (end < it) end = it }
                Stepper(t("结束", "To"), end, start..Timetable.MAX_PERIODS) { end = it }
            }
            Label(t("教学周 · ${formatWeeks(weeks)}", "Weeks · ${formatWeeks(weeks)}"))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(t("全部", "All"), weeks.size == weekCount, Modifier.weight(1f)) { weeks = (1..weekCount).toList() }
                Chip(t("单周", "Odd"), weeks.isNotEmpty() && weeks.all { it % 2 == 1 } && weeks.size == (weekCount + 1) / 2, Modifier.weight(1f)) { weeks = (1..weekCount step 2).toList() }
                Chip(t("双周", "Even"), weeks.isNotEmpty() && weeks.all { it % 2 == 0 } && weeks.size == weekCount / 2, Modifier.weight(1f)) { weeks = (2..weekCount step 2).toList() }
                Chip(t("清空", "None"), weeks.isEmpty(), Modifier.weight(1f)) { weeks = emptyList() }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), maxItemsInEachRow = 8) {
                (1..weekCount).forEach { w ->
                    Chip(w.toString(), w in weeks, Modifier.width(36.dp)) { weeks = if (w in weeks) weeks - w else weeks + w }
                }
            }
            Label(t("颜色", "Colour"))
            ColorChoices(color) { color = it }
            TextField(value = note, onValueChange = { note = it.take(500) }, label = t("备注", "Note"), modifier = Modifier.fillMaxWidth())

            if (conflictWeeks.isNotEmpty()) Text(
                t("与其它课程时间冲突：${formatWeeks(conflictWeeks)}", "Overlaps another class in ${formatWeeks(conflictWeeks).lowercase()}"),
                color = MiuixTheme.colorScheme.error, fontSize = 13.sp,
            )
            error?.let { Text(it, color = MiuixTheme.colorScheme.error, fontSize = 13.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)) {
                TextButton(text = t("取消", "Cancel"), onClick = { visible = false }, modifier = Modifier.weight(1f))
                TextButton(text = t("保存", "Save"), enabled = error == null, modifier = Modifier.weight(1f).testTag("editor_save"),
                    colors = ButtonDefaults.textButtonColorsPrimary(), onClick = { onSave(draft); visible = false })
            }
            if (!isNew && onDelete != null) TextButton(text = t("删除课程", "Delete class"), onClick = { confirmDelete = true },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), colors = ButtonDefaults.textButtonColors(textColor = MiuixTheme.colorScheme.error))
        }
    }
    ConfirmDialog(
        show = confirmDelete,
        title = t("删除「${original.name}」？", "Delete \"${original.name}\"?"),
        message = t("这门课在所有周的安排都会删除，可以撤销。", "All weeks of this class will be removed. You can undo this."),
        confirm = t("删除", "Delete"),
        onConfirm = { confirmDelete = false; onDelete?.invoke(original); visible = false },
        onDismiss = { confirmDelete = false },
    )
}

@Composable
private fun Label(text: String) =
    Text(text, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(top = 4.dp))

@Composable
internal fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier.clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.primary else colors.surfaceContainerHigh)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 13.sp, color = if (selected) colors.onPrimary else colors.onSurfaceContainer, maxLines = 1)
    }
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
        Spacer(Modifier.width(6.dp))
        StepButton("−", t("减少$label", "Decrease ${label.lowercase()}"), value > range.first) { onChange(value - 1) }
        Text(value.toString(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(32.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        StepButton("+", t("增加$label", "Increase ${label.lowercase()}"), value < range.last) { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(symbol: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(colors.surfaceContainerHigh)
            .clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Text(symbol, fontSize = 18.sp, color = if (enabled) colors.onSurfaceContainer else colors.disabledOnSecondaryVariant) }
}

/** 选择周次的对话框（调课 / 复制到某周、跳转到某周共用）。 */
@Composable
internal fun WeekPickerDialog(show: Boolean, title: String, current: Int, thisWeek: Int, maxWeek: Int, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    WindowDialog(show = show, title = title, onDismissRequest = onDismiss) {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..maxWeek).chunked(5).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.forEach { week ->
                        Chip(if (week == thisWeek) "$week·" else week.toString(), week == current, Modifier.weight(1f)) { onSelect(week) }
                    }
                    repeat(5 - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Text(t("「·」标记本周", "\"·\" marks this week"), fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

/** 已停课 / 被调走的周，用于详情和课程页的说明。 */
internal fun Timetable.changeSummary(courseId: String): String? {
    val entries = overridesOf(courseId)
    if (entries.isEmpty()) return null
    val skipped = entries.filter { it.second == Override.Cancelled }.map { it.first.originWeek }
    val moved = entries.filter { it.second is Override.Moved }.map { it.first.originWeek }
    return listOfNotNull(
        moved.takeIf { it.isNotEmpty() }?.let { t("调课：${formatWeeks(it)}", "Moved: ${formatWeeks(it)}") },
        skipped.takeIf { it.isNotEmpty() }?.let { t("停课：${formatWeeks(it)}", "Skipped: ${formatWeeks(it)}") },
    ).joinToString(" · ")
}
