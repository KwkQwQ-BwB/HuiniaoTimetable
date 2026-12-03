package com.irvingwu.huiniaotable.ui.timetable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.irvingwu.huiniaotable.data.AppState
import com.irvingwu.huiniaotable.data.CardStyle
import com.irvingwu.huiniaotable.data.ClassTimes
import com.irvingwu.huiniaotable.data.Occurrence
import com.irvingwu.huiniaotable.data.OccurrenceKey
import com.irvingwu.huiniaotable.data.Rejection
import com.irvingwu.huiniaotable.data.TimetableEdits
import com.irvingwu.huiniaotable.data.conflictsAmong
import com.irvingwu.huiniaotable.data.weekdayName
import com.irvingwu.huiniaotable.t
import com.irvingwu.huiniaotable.ui.icons.AppIcons
import com.irvingwu.huiniaotable.ui.theme.CourseColors
import com.irvingwu.huiniaotable.ui.theme.LocalUiPrefs
import com.irvingwu.huiniaotable.ui.theme.rememberCoursePalette
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.roundToInt

/** 课表上的一列：[day] 是表头显示的星期，[displayDay] 是实际按哪天的课显示（调休补课时不同）。 */
internal data class BoardColumn(val day: Int, val displayDay: Int, val date: LocalDate?, val offDay: Boolean)

/** 从课程详情发起的「调到 / 复制到」：在任意周点选空位完成。 */
internal data class PendingPlacement(val key: OccurrenceKey, val copy: Boolean, val name: String, val span: Int)

private data class DragPreview(val key: OccurrenceKey, val column: Int, val row: Int, val offset: Offset, val target: Pair<Int, Int>?, val valid: Boolean)

internal val GutterWidth = 40.dp

/**
 * 一周的课表网格。交互：
 * - 点空格一次出现「+」，再点一次新建课程；
 * - 点课程看详情（多选状态下切换选中）；
 * - 长按课程不松手拖动：吸附到格子，绿色可放、红色冲突或越界，松手完成调课（按住 Ctrl 为复制）；
 * - 长按课程直接松手：进入多选；
 * - 只选中一门课时，拖动底部把手调整节数。
 */
@Composable
internal fun WeekGrid(
    state: AppState,
    week: Int,
    columns: List<BoardColumn>,
    periods: Int,
    selection: Set<OccurrenceKey>,
    pending: PendingPlacement?,
    copyModifier: Boolean,
    scrollState: ScrollState,
    onCourseTap: (Occurrence) -> Unit,
    onCourseLongPress: (Occurrence) -> Unit,
    onMove: (Occurrence, Int, Int, Boolean) -> Unit,
    onResize: (Occurrence, Int) -> Unit,
    onCreate: (Int, Int) -> Unit,
    onPlace: (Int, Int) -> Unit,
    onRejected: (Rejection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val timetable = state.timetable ?: return
    val prefs = LocalUiPrefs.current
    val palette = rememberCoursePalette()
    val colors = MiuixTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rowHeight = prefs.density.rowHeightDp.dp
    val occurrences = state.occurrencesInWeek(week)
    val conflicts = remember(occurrences) { conflictsAmong(occurrences) }
    val blocks = remember(occurrences, columns, periods, conflicts) {
        columns.map { column -> if (column.offDay) emptyList() else layoutDay(occurrences.filter { it.day == column.displayDay }, periods, conflicts) }
    }
    val times = remember(state.timetable, state.timeTable, state.buildingSchemes, occurrences, periods) { periodStartTimes(state, occurrences, periods) }
    val today = LocalDate.now()
    val todayColumn = columns.indexOfFirst { it.date == today }
    val lunchAfter = state.effectiveLunchBreakSlot
    var armed by remember(week, columns.size) { mutableStateOf<Pair<Int, Int>?>(null) }
    var drag by remember { mutableStateOf<DragPreview?>(null) }
    var resizeDy by remember { mutableFloatStateOf(0f) }
    val pendingTargets = remember(pending, occurrences, columns, periods) {
        pending ?: return@remember emptySet()
        buildSet {
            columns.forEachIndexed { col, column ->
                if (column.offDay) return@forEachIndexed
                for (row in 0 until periods) {
                    val ignore = if (pending.copy) emptySet() else setOf(pending.key)
                    if (TimetableEdits.fits(timetable, week, column.displayDay, row + 1, pending.span, ignore) == null) add(col to row)
                }
            }
        }
    }
    LaunchedEffect(pending) { if (pending != null) armed = null }
    // 手势协程跨重组存活：通过 rememberUpdatedState 读取最新的课表和回调，避免编辑后用旧数据校验落点
    val currentCopy by rememberUpdatedState(copyModifier)
    val currentTimetable by rememberUpdatedState(timetable)
    val onCourseLongPressLatest by rememberUpdatedState(onCourseLongPress)
    val onMoveLatest by rememberUpdatedState(onMove)
    val onResizeLatest by rememberUpdatedState(onResize)
    val onRejectedLatest by rememberUpdatedState(onRejected)

    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (columns.isEmpty()) return@BoxWithConstraints
        val colWidth = (maxWidth - GutterWidth) / columns.size
        val colPx = with(density) { colWidth.toPx() }
        val rowPx = with(density) { rowHeight.toPx() }
        val gutterPx = with(density) { GutterWidth.toPx() }

        fun cellAt(offset: Offset): Pair<Int, Int>? {
            val col = floor((offset.x - gutterPx) / colPx).toInt()
            val row = floor(offset.y / rowPx).toInt()
            return if (col in columns.indices && row in 0 until periods) col to row else null
        }

        fun validity(occurrence: Occurrence, col: Int, row: Int, copy: Boolean): Boolean {
            val column = columns.getOrNull(col) ?: return false
            if (column.offDay) return false
            val ignore = if (copy) emptySet() else setOf(occurrence.key)
            return TimetableEdits.fits(currentTimetable, week, column.displayDay, row + 1, occurrence.span, ignore) == null
        }

        // 拖到可视区域上下边缘时自动滚动，长课表在小屏上也能拖到底
        LaunchedEffect(drag != null) {
            while (drag != null) {
                val d = drag ?: break
                val pointerY = (d.row * rowPx) + d.offset.y + rowPx / 2 - scrollState.value
                val edge = rowPx * 0.8f
                val step = when {
                    pointerY < edge -> -12f
                    pointerY > scrollState.viewportSize - edge -> 12f
                    else -> 0f
                }
                if (step != 0f) {
                    val consumed = scrollState.scrollBy(step)
                    if (consumed != 0f) drag = drag?.copy(offset = d.offset.copy(y = d.offset.y + consumed))
                }
                delay(16)
            }
        }

        Box(Modifier.fillMaxSize().verticalScroll(scrollState, enabled = drag == null)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(rowHeight * periods)
                    .testTag("week_grid")
                    .drawBehind {
                        val line = colors.onSurfaceVariantSummary.copy(alpha = .12f)
                        if (todayColumn >= 0) {
                            drawRect(colors.primary.copy(alpha = .05f), Offset(gutterPx + colPx * todayColumn, 0f), Size(colPx, size.height))
                        }
                        columns.forEachIndexed { col, column ->
                            if (column.offDay) drawRect(line.copy(alpha = .06f), Offset(gutterPx + colPx * col, 0f), Size(colPx, size.height))
                        }
                        for (row in 1 until periods) {
                            val thick = row == lunchAfter
                            drawLine(if (thick) colors.onSurfaceVariantSummary.copy(alpha = .28f) else line, Offset(0f, row * rowPx),
                                Offset(size.width, row * rowPx), strokeWidth = if (thick) 2.dp.toPx() else 1f)
                        }
                        pendingTargets.forEach { (col, row) ->
                            drawRect(colors.primary.copy(alpha = .10f), Offset(gutterPx + colPx * col + 2, row * rowPx + 2), Size(colPx - 4, rowPx - 4))
                        }
                    }
                    .pointerInput(columns, periods, pending, pendingTargets, week) {
                        detectTapGestures { offset ->
                            val cell = cellAt(offset) ?: return@detectTapGestures
                            val column = columns[cell.first]
                            when {
                                pending != null -> if (cell in pendingTargets) onPlace(column.displayDay, cell.second + 1)
                                else onRejected(Rejection.Conflict)
                                column.offDay -> Unit
                                armed == cell -> { armed = null; onCreate(column.displayDay, cell.second + 1) }
                                else -> armed = cell
                            }
                        }
                    },
            ) {
                // 节次与时间
                for (row in 0 until periods) {
                    Column(
                        Modifier.offset(y = rowHeight * row).width(GutterWidth).height(rowHeight),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text((row + 1).toString(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceContainer)
                        if (prefs.showPeriodTimes) times.getOrNull(row)?.let {
                            Text(prefs.timeFormat.format(it).replace(" ", "\n"), fontSize = 9.sp, lineHeight = 10.sp,
                                color = colors.onSurfaceVariantSummary, maxLines = 2)
                        }
                    }
                }

                // 第一次点空格：出现「+」提示
                val armedCell = armed
                AnimatedVisibility(
                    visible = armedCell != null,
                    enter = fadeIn() + scaleIn(initialScale = .85f),
                    exit = fadeOut() + scaleOut(targetScale = .85f),
                    modifier = Modifier.offset(
                        x = GutterWidth + colWidth * (armedCell?.first ?: 0),
                        y = rowHeight * (armedCell?.second ?: 0),
                    ),
                ) {
                    Box(
                        Modifier.size(colWidth, rowHeight).padding(2.dp).clip(RoundedCornerShape(8.dp))
                            .border(1.5.dp, colors.primary.copy(alpha = .6f), RoundedCornerShape(8.dp))
                            .background(colors.primary.copy(alpha = .08f))
                            .semantics { contentDescription = t("新建课程", "New class") },
                        contentAlignment = Alignment.Center,
                    ) { Icon(AppIcons.Add, null, Modifier.size(18.dp), tint = colors.primary) }
                }

                // 拖动时的落点预览
                drag?.target?.let { (col, row) ->
                    val d = drag ?: return@let
                    val occurrence = occurrences.firstOrNull { it.key == d.key } ?: return@let
                    val span = occurrence.span.coerceAtMost(periods - row).coerceAtLeast(1)
                    val accent = if (d.valid) colors.primary else colors.error
                    Box(
                        Modifier.offset(x = GutterWidth + colWidth * col, y = rowHeight * row).size(colWidth, rowHeight * span).padding(2.dp)
                            .border(2.dp, accent, RoundedCornerShape(8.dp)).background(accent.copy(alpha = .12f), RoundedCornerShape(8.dp)),
                    )
                }

                blocks.forEachIndexed { col, columnBlocks ->
                    columnBlocks.forEach { block ->
                        val occurrence = block.occurrence
                        val key = occurrence.key
                        androidx.compose.runtime.key(key) {
                            val selected = key in selection
                            val dragging = drag?.key == key
                            val resizable = selected && selection.size == 1 && pending == null
                            val previewSpan = if (resizable && resizeDy != 0f) {
                                (block.end - block.row + (resizeDy / rowPx).roundToInt()).coerceIn(1, periods - block.row)
                            } else block.end - block.row
                            val laneWidth = colWidth / block.lanes
                            val x by animateDpAsState(GutterWidth + colWidth * col + laneWidth * block.lane, spring(stiffness = Spring.StiffnessMediumLow), label = "x")
                            val y by animateDpAsState(rowHeight * block.row, spring(stiffness = Spring.StiffnessMediumLow), label = "y")
                            val h by animateDpAsState(rowHeight * previewSpan, spring(stiffness = Spring.StiffnessMedium), label = "h")
                            val lift by animateFloatAsState(if (dragging) 1.05f else 1f, label = "lift")
                            val tint = palette.forCourse(occurrence.course)
                            Box(
                                Modifier
                                    .offset { IntOffset(x.roundToPx(), y.roundToPx()) }
                                    .size(laneWidth, h)
                                    .zIndex(if (dragging) 2f else if (selected) 1f else 0f)
                                    .graphicsLayer {
                                        val off = drag?.takeIf { it.key == key }?.offset ?: Offset.Zero
                                        translationX = off.x
                                        translationY = off.y
                                        scaleX = lift
                                        scaleY = lift
                                        shadowElevation = if (dragging) 12.dp.toPx() else 0f
                                        shape = RoundedCornerShape(10.dp)
                                        alpha = if (pending?.key == key && !pending.copy) .45f else 1f
                                    }
                                    .padding(2.dp)
                                    .semantics {
                                        this.selected = selected
                                        contentDescription = listOfNotNull(occurrence.course.name, weekdayName(columns[col].day),
                                            t("第${occurrence.startSlot}-${occurrence.endSlot}节", "periods ${occurrence.startSlot}-${occurrence.endSlot}"),
                                            occurrence.course.room, if (block.conflict) t("时间冲突", "conflict") else null).joinToString("，")
                                    }
                                    .clickable(enabled = pending == null) { onCourseTap(occurrence) }
                                    .pointerInput(key, col, block.row, colPx, rowPx, columns, pending) {
                                        if (pending != null) return@pointerInput
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                drag = DragPreview(key, col, block.row, Offset.Zero, col to block.row, true)
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                val d = drag ?: return@detectDragGesturesAfterLongPress
                                                val off = d.offset + amount
                                                val targetCol = floor((col * colPx + colPx / 2 + off.x) / colPx).toInt()
                                                val targetRow = floor((block.row * rowPx + rowPx / 2 + off.y) / rowPx).toInt()
                                                val target = if (targetCol in columns.indices && targetRow in 0 until periods) targetCol to targetRow else null
                                                if (target != d.target) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                drag = d.copy(offset = off, target = target,
                                                    valid = target != null && validity(occurrence, target.first, target.second, currentCopy))
                                            },
                                            onDragEnd = {
                                                val d = drag
                                                drag = null
                                                if (d == null) return@detectDragGesturesAfterLongPress
                                                val target = d.target
                                                when {
                                                    d.offset.getDistance() < viewConfiguration.touchSlop -> onCourseLongPressLatest(occurrence)
                                                    target == null -> onRejectedLatest(Rejection.OutOfBounds)
                                                    target == (col to block.row) && !currentCopy -> Unit
                                                    !d.valid -> onRejectedLatest(if (columns[target.first].offDay) Rejection.OutOfBounds else Rejection.Conflict)
                                                    else -> onMoveLatest(occurrence, columns[target.first].displayDay, target.second + 1, currentCopy)
                                                }
                                            },
                                            onDragCancel = { drag = null },
                                        )
                                    },
                            ) {
                                CourseCard(occurrence, tint, prefs.cardStyle, selected, block.conflict, h, prefs.showRoom, prefs.showTeacher)
                                if (resizable) ResizeHandle(
                                    color = tint.accent,
                                    modifier = Modifier.align(Alignment.BottomCenter).pointerInput(key, rowPx) {
                                        detectVerticalDragGestures(
                                            onDragEnd = {
                                                val span = (block.end - block.row + (resizeDy / rowPx).roundToInt()).coerceIn(1, periods - block.row)
                                                resizeDy = 0f
                                                if (span != occurrence.span) onResizeLatest(occurrence, span)
                                            },
                                            onDragCancel = { resizeDy = 0f },
                                        ) { change, dy -> change.consume(); resizeDy += dy }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResizeHandle(color: Color, modifier: Modifier) {
    Box(modifier.size(44.dp, 22.dp).semantics { contentDescription = t("拖动调整节数", "Drag to change length") }, contentAlignment = Alignment.Center) {
        Spacer(Modifier.size(26.dp, 5.dp).background(color, CircleShape))
    }
}

/** 课程卡片：三种样式共用同一套信息层级（课程名 → 教室 → 教师）。 */
@Composable
internal fun CourseCard(
    occurrence: Occurrence,
    tint: CourseColors,
    style: CardStyle,
    selected: Boolean,
    conflict: Boolean,
    height: Dp,
    showRoom: Boolean,
    showTeacher: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    val background = when (style) {
        CardStyle.Filled -> tint.container
        CardStyle.Tinted -> tint.container.copy(alpha = .55f)
        CardStyle.Outlined -> colors.surface
    }
    val border = when {
        selected -> colors.primary
        conflict -> colors.error
        style == CardStyle.Outlined -> tint.accent
        else -> Color.Transparent
    }
    Box(
        modifier.fillMaxSize().clip(shape).background(background)
            .border(if (selected) 2.dp else if (conflict || style == CardStyle.Outlined) 1.5.dp else 0.dp, border, shape),
    ) {
        if (style == CardStyle.Tinted) Spacer(Modifier.width(4.dp).fillMaxSize().background(tint.accent))
        Column(Modifier.padding(start = if (style == CardStyle.Tinted) 8.dp else 5.dp, end = 4.dp, top = 5.dp, bottom = 4.dp)) {
            val textColor = if (style == CardStyle.Outlined) tint.accent else tint.onContainer
            Text(occurrence.course.name, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = textColor,
                maxLines = when { height < 52.dp -> 2; height >= 110.dp -> 5; else -> 3 }, overflow = TextOverflow.Ellipsis)
            val details = listOfNotNull(occurrence.course.room?.takeIf { showRoom }, occurrence.course.teacher?.takeIf { showTeacher })
            if (height >= 48.dp) details.forEach {
                Text(it, fontSize = 10.sp, lineHeight = 13.sp, color = textColor.copy(alpha = .85f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (occurrence.moved || conflict) {
            Spacer(Modifier.align(Alignment.TopEnd).padding(4.dp).size(6.dp)
                .background(if (conflict) colors.error else tint.accent, CircleShape))
        }
    }
}

/** 每节课的开始时间：同一行里大多数课程所用的作息方案为准，没课时用默认方案。 */
private fun periodStartTimes(state: AppState, occurrences: List<Occurrence>, periods: Int): List<String?> {
    val fallback = ClassTimes.periods(state.timeTable)
    return (1..periods).map { period ->
        val schemes = occurrences.filter { period in it.startSlot..it.endSlot }.map { state.schemeFor(it.course) }
        val scheme = schemes.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        (scheme?.let { ClassTimes.periods(it) } ?: fallback).getOrNull(period - 1)?.start
    }
}
