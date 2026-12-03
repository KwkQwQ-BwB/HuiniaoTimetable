package com.irvingwu.huiniaotable.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irvingwu.huiniaotable.data.ACCENT_PRESETS
import com.irvingwu.huiniaotable.data.BoardView
import com.irvingwu.huiniaotable.data.CardStyle
import com.irvingwu.huiniaotable.data.Course
import com.irvingwu.huiniaotable.data.Density
import com.irvingwu.huiniaotable.data.EditScope
import com.irvingwu.huiniaotable.data.Occurrence
import com.irvingwu.huiniaotable.data.ThemeMode
import com.irvingwu.huiniaotable.data.TimeFormat
import com.irvingwu.huiniaotable.data.UiPrefs
import com.irvingwu.huiniaotable.data.WeekendMode
import com.irvingwu.huiniaotable.t
import com.irvingwu.huiniaotable.ui.icons.AppIcons
import com.irvingwu.huiniaotable.ui.theme.rememberCoursePalette
import com.irvingwu.huiniaotable.ui.timetable.CourseCard
import com.irvingwu.huiniaotable.ui.timetable.Swatch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 二级页面通用骨架：顶栏 + 返回。 */
@Composable
internal fun SubPage(title: String, onBack: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    BackHandler(onBack = onBack)
    Scaffold(topBar = {
        TopAppBar(title = title, navigationIcon = {
            IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, t("返回", "Back")) }
        })
    }) { insets -> content(insets) }
}

/** 外观与课表显示：所有修改即时生效，可一键恢复默认。 */
@Composable
fun AppearanceScreen(prefs: UiPrefs, onChange: ((UiPrefs) -> UiPrefs) -> Unit, onReset: () -> Unit, onBack: () -> Unit) {
    SubPage(t("外观与显示", "Appearance"), onBack) { insets ->
        LazyColumn(Modifier.fillMaxSize().padding(insets).testTag("appearance_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item { Preview(prefs) }
            section(t("主题", "Theme")) {
                Choice(ThemeMode.entries, prefs.themeMode, { it.label }) { v -> onChange { it.copy(themeMode = v) } }
                val canDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                SwitchPreference(checked = prefs.dynamicColor && canDynamic, enabled = canDynamic,
                    onCheckedChange = { v -> onChange { it.copy(dynamicColor = v) } },
                    title = t("壁纸取色", "Wallpaper colours"),
                    summary = if (canDynamic) t("关闭后使用下方强调色", "Turn off to use an accent colour below") else t("需要 Android 12 及以上", "Requires Android 12+"))
                AccentRow(prefs.accent, enabled = !(prefs.dynamicColor && canDynamic)) { v -> onChange { it.copy(accent = v) } }
            }
            section(t("文字大小", "Text size")) {
                Choice(UiPrefs.TEXT_SCALES, UiPrefs.TEXT_SCALES.minBy { kotlin.math.abs(it - prefs.textScale) },
                    { s -> when (s) { 0.85f -> t("小", "S"); 1f -> t("标准", "M"); 1.15f -> t("大", "L"); else -> t("特大", "XL") } }) { v -> onChange { it.copy(textScale = v) } }
            }
            section(t("课表", "Timetable")) {
                Labeled(t("行高", "Row height")) { Choice(Density.entries, prefs.density, { it.label }) { v -> onChange { it.copy(density = v) } } }
                Labeled(t("课程卡片", "Class cards")) { Choice(CardStyle.entries, prefs.cardStyle, { it.label }) { v -> onChange { it.copy(cardStyle = v) } } }
                Labeled(t("默认视图", "Default view")) { Choice(BoardView.entries, prefs.defaultView, { it.label }) { v -> onChange { it.copy(defaultView = v) } } }
                Labeled(t("周末", "Weekend")) { Choice(WeekendMode.entries, prefs.weekendMode, { it.label }) { v -> onChange { it.copy(weekendMode = v) } } }
                Labeled(t("时间格式", "Time format")) { Choice(TimeFormat.entries, prefs.timeFormat, { it.label }) { v -> onChange { it.copy(timeFormat = v) } } }
                SwitchPreference(checked = prefs.showRoom, onCheckedChange = { v -> onChange { it.copy(showRoom = v) } }, title = t("卡片显示教室", "Show room on cards"))
                SwitchPreference(checked = prefs.showTeacher, onCheckedChange = { v -> onChange { it.copy(showTeacher = v) } }, title = t("卡片显示教师", "Show instructor on cards"))
                SwitchPreference(checked = prefs.showPeriodTimes, onCheckedChange = { v -> onChange { it.copy(showPeriodTimes = v) } }, title = t("显示每节开始时间", "Show period start times"))
                SwitchPreference(checked = prefs.hideLastTwo, onCheckedChange = { v -> onChange { it.copy(hideLastTwo = v) } }, title = t("隐藏最后两节", "Hide last two periods"))
            }
            section(t("编辑", "Editing")) {
                Labeled(t("拖动、调整节数和批量删除作用于", "Dragging, resizing and batch delete apply to")) {
                    Choice(EditScope.entries, prefs.editScope, { if (it == EditScope.ThisWeek) t("仅本周", "This week") else t("每周", "Every week") }) { v ->
                        onChange { it.copy(editScope = v) }
                    }
                }
            }
            item {
                TextButton(text = t("恢复默认外观", "Reset to defaults"), onClick = onReset, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
            }
        }
    }
}

private fun LazyListScope.section(title: String, content: @Composable () -> Unit) {
    item(key = title) {
        SmallTitle(text = title)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
        }
    }
}

@Composable
private fun Labeled(label: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 4.dp)) {
        Text(label, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        content()
    }
}

@Composable
private fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    TabRow(
        tabs = options.map(label),
        selectedTabIndex = options.indexOf(selected).coerceAtLeast(0),
        onTabSelected = { onSelect(options[it]) },
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentRow(current: Long, enabled: Boolean, onPick: (Long) -> Unit) {
    FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ACCENT_PRESETS.forEachIndexed { index, argb ->
            val color = Color(argb.toInt())
            Swatch(if (enabled) color else color.copy(alpha = .35f), selected = enabled && argb == current,
                label = t("强调色 ${index + 1}", "Accent ${index + 1}"), onClick = { if (enabled) onPick(argb) })
        }
    }
}

/** 即时预览：用当前设置渲染两张课程卡片。 */
@Composable
private fun Preview(prefs: UiPrefs) {
    val palette = rememberCoursePalette()
    val samples = listOf(
        Course(t("高等数学", "Calculus"), teacher = t("王老师", "Dr. Wang"), room = "A-301", startSlot = 1, endSlot = 2, id = "p1"),
        Course(t("大学英语", "English"), teacher = t("李老师", "Ms. Li"), room = "B-210", startSlot = 3, endSlot = 4, id = "p2"),
    )
    Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            samples.forEach { course ->
                val height = prefs.density.rowHeightDp.dp * 2
                Box(Modifier.weight(1f).height(height)) {
                    CourseCard(Occurrence(course, 1, 1, 1, course.startSlot, course.endSlot, false), palette.forCourse(course),
                        prefs.cardStyle, selected = false, conflict = false, height = height, showRoom = prefs.showRoom, showTeacher = prefs.showTeacher)
                }
            }
        }
    }
}
