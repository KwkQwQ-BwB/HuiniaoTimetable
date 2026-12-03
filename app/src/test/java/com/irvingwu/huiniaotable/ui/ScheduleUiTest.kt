package com.irvingwu.huiniaotable.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.irvingwu.huiniaotable.data.BoardView
import com.irvingwu.huiniaotable.data.Course
import com.irvingwu.huiniaotable.data.Library
import com.irvingwu.huiniaotable.data.LibraryCodec
import com.irvingwu.huiniaotable.data.OccurrenceKey
import com.irvingwu.huiniaotable.data.Override
import com.irvingwu.huiniaotable.data.Schedule
import com.irvingwu.huiniaotable.data.ThemeMode
import com.irvingwu.huiniaotable.data.Timetable
import com.irvingwu.huiniaotable.data.TimetableRepository
import com.irvingwu.huiniaotable.data.UiPrefs
import com.irvingwu.huiniaotable.data.withCourseIds
import com.irvingwu.huiniaotable.ui.theme.HuiniaoTimetableTheme
import com.irvingwu.huiniaotable.ui.timetable.ScheduleTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * 课表页的端到端交互测试（Robolectric 渲染真实 Compose 界面）：拖动调课、点空格建课、多选、撤销快捷键。
 * 同时把关键界面截图到 app/build/screenshots，供 PR 展示。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w411dp-h891dp-xxhdpi")
class ScheduleUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val monday = LocalDate.now().with(DayOfWeek.MONDAY).minusWeeks(2) // 今天在第 3 周
    private val week = 3

    private val courses = listOf(
        Course("高等数学", teacher = "王老师", room = "A-301", dayOfWeek = 1, startSlot = 1, endSlot = 2, weeks = (1..16).toList()),
        Course("大学英语", teacher = "李老师", room = "B-210", dayOfWeek = 1, startSlot = 3, endSlot = 4, weeks = (1..16).toList()),
        Course("线性代数", room = "A-105", dayOfWeek = 2, startSlot = 1, endSlot = 2, weeks = (1..16).toList()),
        Course("大学物理", room = "C-402", dayOfWeek = 3, startSlot = 3, endSlot = 4, weeks = (1..16).toList()),
        Course("程序设计", teacher = "赵老师", room = "实验楼 201", dayOfWeek = 4, startSlot = 5, endSlot = 7, weeks = (1..16).toList()),
        Course("体育", room = "操场", dayOfWeek = 5, startSlot = 3, endSlot = 4, weeks = (1..16).toList()),
        Course("思想政治", room = "D-101", dayOfWeek = 2, startSlot = 5, endSlot = 6, weeks = (1..16 step 2).toList()),
        Course("物理实验", room = "实验楼 305", dayOfWeek = 3, startSlot = 4, endSlot = 5, weeks = (1..16).toList()),
    )

    private fun seed(ui: UiPrefs = UiPrefs(dynamicColor = false)) {
        TimetableRepository.init(ApplicationProvider.getApplicationContext<Context>())
        val table = Timetable("ui", "2026 秋季学期", Schedule(courses = courses, lastTeachingWeek = 16).withCourseIds(), monday)
        TimetableRepository.restoreBackup(LibraryCodec.encode(Library(listOf(table), table.id), ui.toJson()))
        TimetableRepository.backToCurrentWeek()
        TimetableRepository.consumeMessage()
    }

    private fun showSchedule() = compose.setContent {
        val state by TimetableRepository.state.collectAsStateWithLifecycle()
        HuiniaoTimetableTheme(state.ui) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.background)) {
                ScheduleTab(state, onImport = {}, onOpenTimetables = {})
            }
        }
    }

    private val state get() = TimetableRepository.state.value
    private fun id(name: String) = state.timetable!!.courses.first { it.name == name }.id

    @Before fun setUp() = seed()

    @Test
    fun `周视图显示本周课程与冲突提示`() {
        showSchedule()
        compose.onNodeWithText("第 $week 周").assertExists()
        compose.onAllNodesWithText("高等数学", substring = true).onFirst().assertExists()
        // 大学物理 3-4 与物理实验 4-5 在周三重叠
        compose.onNodeWithText("本周有 2 节课时间冲突", substring = true).assertExists()
        shot("week-light")
    }

    @Test
    fun `长按拖动课程到右侧空格完成调课 并可用快捷键撤销重做`() {
        showSchedule()
        val grid = compose.onNodeWithTag("week_grid").fetchSemanticsNode().size
        val density = compose.density.density
        val colWidth = (grid.width - 40 * density) / 5
        compose.onAllNodesWithText("高等数学", substring = true).onFirst().performTouchInput {
            down(center)
            advanceEventTime(800)
            repeat(10) { moveBy(Offset(colWidth * 2 / 10, 0f)); advanceEventTime(16) }
            up()
        }
        compose.waitForIdle()
        val key = OccurrenceKey(id("高等数学"), week)
        assertEquals(Override.Moved(week, 3, 1, 2), state.timetable!!.overrides[key])
        assertTrue("其它周不受影响", state.occurrencesInWeek(week + 1).any { it.course.name == "高等数学" && it.day == 1 })

        val tab = compose.onNodeWithTag("schedule_tab")
        tab.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        compose.waitForIdle()
        assertTrue(state.timetable!!.overrides.isEmpty())
        tab.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) } }
        compose.waitForIdle()
        assertEquals(1, state.timetable!!.overrides.size)
    }

    @Test
    fun `拖到有课的格子被拒绝 课表不变`() {
        showSchedule()
        val grid = compose.onNodeWithTag("week_grid").fetchSemanticsNode().size
        val colWidth = (grid.width - 40 * compose.density.density) / 5
        compose.onAllNodesWithText("高等数学", substring = true).onFirst().performTouchInput {
            down(center)
            advanceEventTime(800)
            repeat(10) { moveBy(Offset(colWidth / 10, 0f)); advanceEventTime(16) } // 周二 1-2 节是线性代数
            up()
        }
        compose.waitForIdle()
        assertTrue(state.timetable!!.overrides.isEmpty())
        assertEquals("那个时间已经有课了", state.message)
    }

    @Test
    fun `点两次空格新建课程`() {
        showSchedule()
        val grid = compose.onNodeWithTag("week_grid")
        val size = grid.fetchSemanticsNode().size
        val density = compose.density.density
        val colWidth = (size.width - 40 * density) / 5
        val rowHeight = 64 * density
        val target = Offset(40 * density + colWidth * 4.5f, rowHeight * 7.5f) // 周五第 8 节
        grid.performTouchInput { click(target) }
        compose.waitForIdle()
        grid.performTouchInput { click(target) }
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("editor_name")).or(hasTestTag("editor_name") and hasSetTextAction()))
            .performTextInput("自习")
        // 底部面板在独立窗口里，Robolectric 下坐标点击会落到遮罩上，改用语义点击
        compose.onNodeWithTag("editor_save").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
        val added = state.timetable!!.courses.single { it.name == "自习" }
        assertEquals(Triple(5, 8, 9), Triple(added.dayOfWeek, added.startSlot, added.endSlot))
        assertTrue(added.manual)
    }

    @Test
    fun `长按松手进入多选 批量本周停课`() {
        showSchedule()
        compose.onAllNodesWithText("高等数学", substring = true).onFirst().performTouchInput { down(center); advanceEventTime(800); up() }
        compose.onAllNodesWithText("大学英语", substring = true).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已选 2 节").assertExists()
        shot("selection")
        compose.onNodeWithTag("schedule_tab").performKeyInput { pressKey(Key.Delete) }
        compose.waitForIdle()
        assertTrue(state.occurrencesInWeek(week).none { it.course.name in setOf("高等数学", "大学英语") })
        assertTrue(state.occurrencesInWeek(week + 1).count { it.course.name in setOf("高等数学", "大学英语") } == 2)
    }

    @Test
    fun `深色主题 描边卡片 日视图截图`() {
        seed(UiPrefs(themeMode = ThemeMode.Dark, dynamicColor = false, accent = 0xFF6750A4))
        showSchedule()
        shot("week-dark")
        TimetableRepository.updateUi { it.copy(themeMode = ThemeMode.Light, cardStyle = com.irvingwu.huiniaotable.data.CardStyle.Tinted, showTeacher = true) }
        compose.waitForIdle()
        shot("week-tinted")
        TimetableRepository.updateUi { it.copy(defaultView = BoardView.Day) }
        compose.onNodeWithTag("schedule_tab").performKeyInput { pressKey(Key.V) }
        compose.waitForIdle()
        compose.onNodeWithTag("day_agenda").assertExists()
        shot("day-view")
    }

    @Test
    fun `外观页截图`() {
        compose.setContent {
            val s by TimetableRepository.state.collectAsStateWithLifecycle()
            HuiniaoTimetableTheme(s.ui) { AppearanceScreen(s.ui, TimetableRepository::updateUi, TimetableRepository::resetUi, onBack = {}) }
        }
        shot("appearance")
    }

    /** 直接把窗口 View 绘制到位图（Robolectric 下 PixelCopy 截图不可用）。底部面板等弹窗在独立窗口中，不在截图内。 */
    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
