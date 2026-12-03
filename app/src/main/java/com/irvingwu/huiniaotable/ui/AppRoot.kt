package com.irvingwu.huiniaotable.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irvingwu.huiniaotable.data.AppState
import com.irvingwu.huiniaotable.data.CalendarSyncManager
import com.irvingwu.huiniaotable.data.EditResult
import com.irvingwu.huiniaotable.data.LibraryCodec
import com.irvingwu.huiniaotable.data.MessageAction
import com.irvingwu.huiniaotable.data.Phase
import com.irvingwu.huiniaotable.data.TimetableRepository
import com.irvingwu.huiniaotable.notify.ClassNotifier
import com.irvingwu.huiniaotable.t
import com.irvingwu.huiniaotable.ui.icons.AppIcons
import com.irvingwu.huiniaotable.ui.theme.HuiniaoTimetableTheme
import com.irvingwu.huiniaotable.ui.timetable.ConfirmDialog
import com.irvingwu.huiniaotable.ui.timetable.ScheduleTab
import com.irvingwu.huiniaotable.ui.timetable.applyEdit
import com.irvingwu.huiniaotable.widget.TimetableWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.anim.SinOutEasing
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.SnackbarResult
import top.yukonga.miuix.kmp.basic.TopAppBar
import java.time.LocalDate

private enum class SubScreen { None, Debug, ClassTimes, Holidays, Import, Appearance, Timetables }

private enum class MainTab(val icon: ImageVector) {
    Schedule(AppIcons.DateRange),
    Courses(AppIcons.List),
    Settings(AppIcons.Settings),
    ;

    val label: String
        get() = when (this) {
            Schedule -> t("课表", "Timetable")
            Courses -> t("课程", "Courses")
            Settings -> t("设置", "Settings")
        }
}

@Composable
fun HuiniaoApp() {
    val state by TimetableRepository.state.collectAsStateWithLifecycle()

    HuiniaoTimetableTheme(prefs = state.ui) {
        val snackbarHostState = remember { SnackbarHostState() }

        LaunchedEffect(Unit) { TimetableRepository.onLaunch() }

        // 课表 / 周次 / 调休 / 作息变化时，同步刷新桌面控件与上课提醒
        val context = LocalContext.current
        LaunchedEffect(state.timetable, state.currentWeek, state.holidays, state.makeupOverrides, state.classNotify, state.buildingSchemes) {
            TimetableWidgetProvider.updateAll(context)
            ClassNotifier.refresh(context)
        }

        LaunchedEffect(state.messageSeq) {
            val message = state.message ?: return@LaunchedEffect
            val action = state.messageAction
            TimetableRepository.consumeMessage()
            val result = snackbarHostState.showSnackbar(message, if (action == MessageAction.Undo) t("撤销", "Undo") else null)
            if (result == SnackbarResult.ActionPerformed && action == MessageAction.Undo) TimetableRepository.undo()
        }

        when (state.phase) {
            Phase.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            Phase.LoggedOut, Phase.Ready -> MainScreen(state, snackbarHostState)
        }
    }
}

@Composable
private fun MainScreen(state: AppState, snackbarHostState: SnackbarHostState) {
    var tab by rememberSaveable { mutableStateOf(MainTab.Schedule) }
    var pickTermStart by rememberSaveable { mutableStateOf(false) }
    var showCalendarDialog by remember { mutableStateOf(false) }
    var currentSubScreen by rememberSaveable { mutableStateOf(SubScreen.None) }
    var pendingRestore by remember { mutableStateOf<Pair<String, Int>?>(null) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    fun snack(text: String) = coroutineScope.launch { snackbarHostState.showSnackbar(text) }

    suspend fun syncCalendar() {
        snackbarHostState.showSnackbar(t("正在将全学期课程写入系统日历日程…", "Adding this semester's classes to the system calendar…"))
        CalendarSyncManager.syncToSystemCalendar(context, state)
            .onSuccess { count -> snackbarHostState.showSnackbar(t("已将 $count 节课程同步至系统日历", "Synced $count class sessions to the calendar.")) }
            .onFailure { err -> snackbarHostState.showSnackbar(t("写入失败：${err.message ?: "日历写入异常"}", "Sync failed: ${err.message ?: "Calendar error"}")) }
    }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
        if (permissions[Manifest.permission.WRITE_CALENDAR] == true) coroutineScope.launch { syncCalendar() }
        else snack(t("同步失败：未授予日历写入权限", "Sync failed: calendar write permission not granted"))
    }
    val classNotifyPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            TimetableRepository.setClassNotify(true)
            ClassNotifier.refresh(context)
        } else snack(t("未授予通知权限，无法显示上课提醒", "Notification permission is required for class reminders"))
    }
    val requestClassNotify: (Boolean) -> Unit = { enabled ->
        when {
            !enabled || ClassNotifier.canPost(context) -> {
                TimetableRepository.setClassNotify(enabled)
                ClassNotifier.refresh(context)
            }
            else -> classNotifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val calendarPermissions = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
    val executeCalendarSync: () -> Unit = {
        if (CalendarSyncManager.hasCalendarPermission(context)) coroutineScope.launch { syncCalendar() }
        else calendarPermissionLauncher.launch(calendarPermissions)
    }
    val executeCalendarClear: () -> Unit = {
        if (CalendarSyncManager.hasCalendarPermission(context)) coroutineScope.launch {
            snackbarHostState.showSnackbar(t("正在从系统日历中清理已导入日程…", "Removing imported classes from the system calendar…"))
            CalendarSyncManager.clearAllSyncedEvents(context)
                .onSuccess { count -> snackbarHostState.showSnackbar(t("已从系统日历清除 $count 条课程日程", "Removed $count class events from the calendar.")) }
                .onFailure { err -> snackbarHostState.showSnackbar(t("清理失败：${err.message ?: "日历清理异常"}", "Cleanup failed: ${err.message ?: "Calendar error"}")) }
        } else calendarPermissionLauncher.launch(calendarPermissions)
    }

    // ---- 备份：导出为 JSON 文件；恢复前先完整校验并确认
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(TimetableRepository.exportBackup().toByteArray()) }
                        ?: error("no stream")
                }.isSuccess
            }
            snackbarHostState.showSnackbar(if (ok) t("备份已导出", "Backup exported") else t("导出失败", "Export failed"))
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            require(out.size() <= MAX_BACKUP) { t("备份文件过大", "Backup file is too large") }
                        }
                        out.toString(Charsets.UTF_8.name())
                    } ?: error(t("文件无法打开", "Could not open file"))
                    text to LibraryCodec.decode(text).first.timetables.size
                }
            }
            result.onSuccess { pendingRestore = it }
                .onFailure { snackbarHostState.showSnackbar(it.message ?: t("不是有效的备份文件", "Not a valid backup file")) }
        }
    }

    val pageState = rememberSaveableStateHolder()
    AnimatedContent(
        targetState = currentSubScreen,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val direction = if (targetState == SubScreen.None) -1 else 1
            (slideInHorizontally(tween(300, easing = SinOutEasing)) { direction * it / 3 } + fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(tween(250, easing = SinOutEasing)) { -direction * it / 5 } + fadeOut(tween(180)))
        },
        label = "PageTransition",
    ) { page ->
        val back = { currentSubScreen = SubScreen.None }
        when (page) {
            SubScreen.Debug -> DebugScreen(state = state, onBack = back)
            SubScreen.ClassTimes -> ClassTimesScreen(
                state = state,
                onBack = back,
                onSelectCampus = { TimetableRepository.setCampus(it) },
                onSelectBuilding = { TimetableRepository.setBuilding(it) },
                onSelectBuildingScheme = { key, scheme -> TimetableRepository.setBuildingScheme(key, scheme) },
                onImportConfig = { TimetableRepository.importScheduleConfig(it) },
                onResetConfig = { TimetableRepository.resetScheduleConfig() },
                onUpdatePeriodTime = { id, slot, s, e -> TimetableRepository.updatePeriodTime(id, slot, s, e) },
                onSelectLunchBreakSlot = { TimetableRepository.setLunchBreakSlot(it) },
                onSaveScheme = { id, label, campus, periods, isDefault -> TimetableRepository.saveScheme(id, label, campus, periods, isDefault) },
                onDeleteScheme = { id -> TimetableRepository.deleteScheme(id) },
            )
            SubScreen.Holidays -> HolidaysScreen(
                state = state,
                onBack = back,
                onSelectWeekendMode = { TimetableRepository.setWeekendMode(it) },
                onSelectHolidayRegion = { TimetableRepository.setHolidayRegion(it) },
                onSelectHolidaySource = { TimetableRepository.setHolidaySource(it) },
                onSetHolidayCustomMirror = { TimetableRepository.setHolidayCustomMirror(it) },
                onRefreshHolidays = { TimetableRepository.refreshHolidays() },
                onAddHolidayOverride = { d, n, o -> TimetableRepository.addHolidayOverride(d, n, o) },
                onRemoveHolidayOverride = { TimetableRepository.removeHolidayOverride(it) },
                onSetMakeup = { d, w -> TimetableRepository.setMakeupMapping(d, w) },
                onClearMakeup = { TimetableRepository.clearMakeupMapping(it) },
            )
            SubScreen.Import -> WebImportScreen(state, onBack = back, onSave = TimetableRepository::saveImport)
            SubScreen.Appearance -> AppearanceScreen(state.ui, onChange = TimetableRepository::updateUi, onReset = TimetableRepository::resetUi, onBack = back)
            SubScreen.Timetables -> TimetablesScreen(state, onBack = back)
            SubScreen.None -> pageState.SaveableStateProvider("main") {
                val scrollBehavior = androidx.compose.runtime.key(tab) { MiuixScrollBehavior() }
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = { if (tab != MainTab.Schedule) TopAppBar(title = tab.label, scrollBehavior = scrollBehavior) },
                    bottomBar = {
                        NavigationBar {
                            MainTab.entries.forEach { entry ->
                                NavigationBarItem(selected = tab == entry, onClick = { tab = entry }, icon = entry.icon, label = entry.label)
                            }
                        }
                    },
                ) { innerPadding ->
                    Box(
                        Modifier.fillMaxSize().padding(innerPadding)
                            .then(if (tab == MainTab.Schedule) Modifier else Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)),
                    ) {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = { fadeIn(tween(180, easing = SinOutEasing)) togetherWith fadeOut(tween(120)) },
                            label = "MainTabTransition",
                        ) { currentTab ->
                            when (currentTab) {
                                MainTab.Schedule -> ScheduleTab(state, onImport = { currentSubScreen = SubScreen.Import },
                                    onOpenTimetables = { currentSubScreen = SubScreen.Timetables })
                                MainTab.Courses -> CoursesContent(state = state, onRefresh = { currentSubScreen = SubScreen.Import })
                                MainTab.Settings -> SettingsContent(
                                    state = state,
                                    onImport = { currentSubScreen = SubScreen.Import },
                                    onSyncCalendar = { showCalendarDialog = true },
                                    onSetTermStart = { TimetableRepository.setTermStart(it) },
                                    onOpenAppearance = { currentSubScreen = SubScreen.Appearance },
                                    onOpenTimetables = { currentSubScreen = SubScreen.Timetables },
                                    onExportBackup = { exportLauncher.launch("huiniao-backup-${LocalDate.now()}.json") },
                                    onRestoreBackup = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                                    onClassNotify = requestClassNotify,
                                    onOpenDebug = { currentSubScreen = SubScreen.Debug },
                                    onClearTimetable = {
                                        applyEdit(t("清空当前课表", "Clear timetable")) { table ->
                                            EditResult.Ok(table.copy(schedule = table.schedule.copy(courses = emptyList()), overrides = emptyMap()))
                                        }
                                    },
                                    onOpenClassTimes = { currentSubScreen = SubScreen.ClassTimes },
                                    onSyncNow = { TimetableRepository.syncNow() },
                                    onAutoSync = TimetableRepository::setAutoSync,
                                    onSignOut = {
                                        // WebView 只用于教务登录，清掉全部 Cookie 才算真正退出
                                        android.webkit.CookieManager.getInstance().removeAllCookies(null)
                                        TimetableRepository.forgetPortalSession()
                                    },
                                    onOpenHolidays = { currentSubScreen = SubScreen.Holidays },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    CalendarSyncDialog(
        show = showCalendarDialog,
        state = state,
        onDismissRequest = { showCalendarDialog = false },
        onConfirmSync = executeCalendarSync,
        onClearSync = executeCalendarClear,
        onNavigateToSetTermStart = { pickTermStart = true },
    )
    if (pickTermStart) PickDateDialog(
        title = t("开学日期", "Term start"), current = state.termStart,
        onConfirm = { TimetableRepository.setTermStart(it); pickTermStart = false },
        onDismiss = { pickTermStart = false },
    )
    ConfirmDialog(
        show = pendingRestore != null,
        title = t("从备份恢复？", "Restore from backup?"),
        message = t("备份中有 ${pendingRestore?.second} 张课表，将替换本机现有的全部课表和外观设置。",
            "The backup has ${pendingRestore?.second} timetable(s). It will replace all timetables and appearance settings on this device."),
        confirm = t("恢复", "Restore"),
        onConfirm = {
            val text = pendingRestore?.first
            pendingRestore = null
            if (text != null) runCatching { TimetableRepository.restoreBackup(text) }.onFailure { snack(it.message ?: t("恢复失败", "Restore failed")) }
        },
        onDismiss = { pendingRestore = null },
    )
}

private const val MAX_BACKUP = 4 * 1024 * 1024
