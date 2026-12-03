package com.irvingwu.huiniaotable.data

import android.content.Context
import com.irvingwu.huiniaotable.t as tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class Phase { Loading, LoggedOut, Ready }

/** 提示条上可附带的操作。 */
enum class MessageAction { Undo }

/** 教务同步状态。[connected]：本机保存着可用的登录会话；[error]：最近一次同步失败的原因。 */
data class SyncStatus(
    val connected: Boolean = false,
    val host: String = "",
    val autoSync: Boolean = true,
    val running: Boolean = false,
    val lastSyncAt: Long = 0L,
    val error: String? = null,
)

data class AppState(
    val phase: Phase = Phase.Loading,
    val jwxtBaseUrl: String = Prefs.DEFAULT_JWXT_BASE_URL,
    val scheduleConfigName: String = tr("标准高校作息表", "Standard University Schedule"),
    val library: Library = Library.Empty,
    val terms: List<KbParser.Term> = emptyList(),
    val currentWeek: Int = 1,
    val selectedWeek: Int = 1,
    val selectedWeekTouched: Boolean = false,
    val campus: Campus = Campus.Default,
    val building: CampusBuilding? = null,
    val buildingSchemes: Map<String, CampusBuilding> = emptyMap(),
    val holidays: HolidayYear? = null,
    val holidayOverrides: List<HolidayOverride> = emptyList(),
    val holidayFetchedAt: Long = 0L,
    val holidayRegion: HolidayRegion = HolidayRegion.NONE,
    val holidaySource: HolidaySource = HolidaySource.AUTO,
    val holidayCustomMirror: String = "",
    /** 自动推断的「调休上班日 -> 补周几」。 */
    val makeupGuesses: Map<LocalDate, Int> = emptyMap(),
    /** 用户手动改过的调休补课设置（0 表示不补课）。 */
    val makeupOverrides: Map<LocalDate, Int> = emptyMap(),
    val classNotify: Boolean = false,
    /** 中午时段 / 午休开始节次设置（0 表示自动跟随相差最大的两节）。 */
    val lunchBreakSlotOverride: Int = 0,
    val ui: UiPrefs = UiPrefs(),
    val sync: SyncStatus = SyncStatus(),
    val history: History<Timetable> = History(),
    val message: String? = null,
    val messageAction: MessageAction? = null,
    val messageSeq: Long = 0L,
) {
    /** 当前使用的课表。 */
    val timetable: Timetable? get() = library.active
    val schedule: Schedule? get() = timetable?.schedule
    val termStart: LocalDate? get() = timetable?.termStart
    val term: String get() = schedule?.term.orEmpty()
    val fetchedAt: Long get() = schedule?.fetchedAt ?: 0L
    val weekendMode: WeekendMode get() = ui.weekendMode
    val hideEvening: Boolean get() = ui.hideLastTwo
    val dynamicColor: Boolean get() = ui.dynamicColor

    /**
     * 课表的最大周次：以实际有排课的教学周为准，杜绝教务下拉框预设的 30 周占位；
     * 若当前周已超过排课周（如考试周），则允许显示至当前周。
     */
    val maxWeek: Int
        get() = (timetable?.weekCount ?: 18).coerceAtLeast(currentWeek)

    val lastTeachingWeek: Int get() = maxWeek

    /** 还没设置开学日期。 */
    val needsTermStart: Boolean get() = termStart == null

    /** 当前生效的午休开始节次（即第几节课后开始午休，默认是相邻节次相差最大的那两节）。 */
    val effectiveLunchBreakSlot: Int
        get() {
            if (lunchBreakSlotOverride > 0) return lunchBreakSlotOverride
            return ClassTimes.defaultLunchBreakSlot(timeTable)
        }

    /** 认不出楼栋时用的默认方案。 */
    val timeTable: CampusBuilding
        get() {
            val preferred = building
            return if (preferred != null && preferred.campus == campus.label) preferred else campus.defaultBuilding
        }

    /** 某门课实际用哪套上课时间：按教室所在楼栋判断。 */
    fun schemeFor(course: Course): CampusBuilding =
        ClassTimes.resolveScheme(course.campus, course.room, buildingSchemes, timeTable)

    fun timeTextFor(course: Course): String =
        ClassTimes.timeTextFor(course.startSlot, course.endSlot, schemeFor(course))

    /** 课表里出现过的楼栋，用于在设置页逐个校准。 */
    val buildingKeys: List<String>
        get() = schedule?.courses
            ?.mapNotNull { ClassTimes.buildingKeyOf(it.campus, it.room) }
            ?.distinct()
            ?.sorted()
            ?: emptyList()

    fun schemeForKey(key: String): CampusBuilding =
        ClassTimes.schemeForKey(key, buildingSchemes) ?: timeTable

    private val weekCache = java.util.concurrent.ConcurrentHashMap<Int, List<Occurrence>>()

    /** 第 [week] 周实际出现的课次（含调课）。按周缓存，界面多次查询不重复计算。 */
    fun occurrencesInWeek(week: Int): List<Occurrence> {
        val table = timetable ?: return emptyList()
        return weekCache.getOrPut(week) { table.occurrencesInWeek(week) }
    }

    /** 被手动调过课的课程门数。 */
    val movedCourseCount: Int get() = timetable?.changedCourseCount ?: 0

    /** 某一周的 7 个日期。 */
    fun datesOf(week: Int): List<LocalDate> {
        val start = termStart ?: return emptyList()
        val monday = start.minusDays((start.dayOfWeek.value - 1).toLong()).plusWeeks((week - 1).toLong())
        return (0..6).map { monday.plusDays(it.toLong()) }
    }

    /** 某个日期属于第几教学周；不在学期内返回 null。 */
    fun weekOf(date: LocalDate): Int? {
        val start = termStart ?: return null
        val monday = start.minusDays((start.dayOfWeek.value - 1).toLong())
        val days = ChronoUnit.DAYS.between(monday, date)
        if (days < 0 || days >= maxWeek * 7L) return null
        return (days / 7).toInt() + 1
    }

    /** 某个日期实际上的课次（已处理放假、调休补课和调课）。 */
    fun occurrencesOnDate(date: LocalDate): List<Occurrence> {
        val week = weekOf(date) ?: return emptyList()
        if (isOffDay(date)) return emptyList()
        val day = displayDayOfWeek(date, week)
        return occurrencesInWeek(week).filter { it.day == day }
    }

    /** 某个日期的课，课程的星期和节次已换成实际上课的位置（供通知、小组件、日历使用）。 */
    internal fun classesOnDate(date: LocalDate): List<Course> = occurrencesOnDate(date).map {
        it.course.copy(dayOfWeek = date.dayOfWeek.value, startSlot = it.startSlot, endSlot = it.endSlot, rowIndex = it.startSlot - 1)
    }.sortedBy { it.startSlot }

    fun holidayOn(date: LocalDate): HolidayDay? = holidays?.dayOn(date)

    fun isOffDay(date: LocalDate): Boolean = holidays?.isOffDay(date) == true

    fun isMakeupWorkday(date: LocalDate): Boolean = holidays?.isMakeupWorkday(date) == true

    /** 调休补课推断结果。外部（仓库）没预先算的话，这里按放假数据自己算一份。 */
    private val effectiveGuesses: Map<LocalDate, Int> by lazy {
        if (makeupGuesses.isNotEmpty()) makeupGuesses else MakeupGuesser.guess(holidays?.days.orEmpty())
    }

    /** 调休上班日按哪一天的课来上。用户设置优先，其次自动推断。 */
    val makeupMap: Map<LocalDate, Int> by lazy {
        val merged = LinkedHashMap(effectiveGuesses)
        makeupOverrides.forEach { (date, day) ->
            if (day in 1..7) merged[date] = day else merged.remove(date)
        }
        merged
    }

    fun effectiveDayOfWeek(date: LocalDate): Int =
        makeupMap[date]?.takeIf { it in 1..7 } ?: date.dayOfWeek.value

    /** 这一周里某个星期几是否有课。 */
    fun hasCoursesOn(dayOfWeek: Int, week: Int): Boolean =
        occurrencesInWeek(week).any { it.day == dayOfWeek }

    /**
     * 这一列实际按星期几的课显示。调休上班日优先按「补的那天」，
     * 补的那天这一周没课时，退回当天本来的星期（避免出现空白列）。
     */
    fun displayDayOfWeek(date: LocalDate, week: Int): Int {
        val effective = effectiveDayOfWeek(date)
        if (effective == date.dayOfWeek.value) return effective
        if (hasCoursesOn(effective, week)) return effective
        return if (hasCoursesOn(date.dayOfWeek.value, week)) date.dayOfWeek.value else effective
    }

    /** 这一列是不是在「补别的星期」，返回「补周三」这样的标签。 */
    fun makeupLabelFor(date: LocalDate, week: Int): String? {
        if (holidays?.isMakeupWorkday(date) != true) return null
        val display = displayDayOfWeek(date, week)
        if (display == date.dayOfWeek.value) return null
        val day = MakeupGuesser.weekdayLabel(display)
        return tr("补$day", "Makeup: $day")
    }

    /**
     * 某一周实际显示哪几列。
     *
     * 周一到周五固定显示；周六周日**逐列判断**：那一列有课就显示（不管是调休补课还是本来就有），
     * 没课就隐藏；两天都有就都显示。
     */
    fun visibleDays(week: Int): List<Int> = when (weekendMode) {
        WeekendMode.Always -> (1..7).toList()
        WeekendMode.Hide -> (1..5).toList()
        WeekendMode.Auto -> {
            val weekDates = datesOf(week)
            buildList {
                addAll(1..5)
                for (day in 6..7) {
                    val date = weekDates.getOrNull(day - 1)
                    val displayDay = date?.let { displayDayOfWeek(it, week) } ?: day
                    if (hasCoursesOn(displayDay, week)) add(day)
                }
            }
        }
    }

    /** 这一周是否会显示任何一列周末。 */
    fun showWeekendFor(week: Int): Boolean = visibleDays(week).any { it >= 6 }

    /** 本年需要处理的调休上班日。 */
    val makeupWorkdays: List<HolidayDay>
        get() = holidays?.days?.values
            ?.filter { !it.isOffDay }
            ?.sortedBy { it.date }
            ?: emptyList()

    fun makeupGuessFor(date: LocalDate): Int? = effectiveGuesses[date]
}

/** 导入新课表时：更新当前课表，还是另建一张（换学期）。 */
enum class ImportMode { UpdateActive, NewTimetable }

/**
 * 课表仓库：课表库（多张课表）、撤销历史、个性化设置、调休数据都在这里。
 *
 * 课表通过「网页 / 文件导入」、教务同步或手动编辑更新。App 不保存学号和密码；网页导入后只把该教务站点的
 * 登录 Cookie 用 Android Keystore 加密保存，用于打开 App 时自动同步。
 * 所有课表编辑都经 [edit] 统一校验、记录撤销历史并持久化，界面只读 [state]。
 */
object TimetableRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val holidayMutex = Mutex()

    /** 单线程写盘，保证保存顺序与编辑顺序一致。 */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val diskDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val _state = MutableStateFlow(AppState())

    val state: StateFlow<AppState> = _state.asStateFlow()

    private var prefsOrNull: Prefs? = null
    private var store: TimetableStore? = null
    private var launchHandled = false
    private val syncing = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 内存里的登录会话（落盘的是密文）；Keystore 不可用时只在本次运行内有效。 */
    @Volatile private var portalSession: PortalSession? = null

    /** 测试可替换成离线实现；默认真的去请求教务系统。 */
    internal var portalFetcher: (PortalSession) -> PortalSync.Outcome = { PortalSync.fetch(it) }

    private val prefs: Prefs
        get() = prefsOrNull ?: error("TimetableRepository.init() 还没有被调用")

    @Synchronized
    fun init(context: Context) {
        if (prefsOrNull != null) return
        val prefs = Prefs(context)
        prefsOrNull = prefs
        val store = TimetableStore(context.filesDir)
        this.store = store

        prefs.scheduleConfigJson?.let { ClassTimes.importJson(it) }
        val library = loadLibrary(context, prefs, store)

        _state.value = AppState(
            jwxtBaseUrl = prefs.jwxtBaseUrl,
            scheduleConfigName = ClassTimes.configName,
            phase = if (library.active?.courses?.isNotEmpty() == true) Phase.Ready else Phase.LoggedOut,
            library = library,
            campus = prefs.campus,
            building = prefs.building,
            buildingSchemes = parseBuildingSchemes(prefs.buildingSchemesJson),
            holidayFetchedAt = prefs.holidayFetchedAt,
            holidayRegion = prefs.holidayRegion,
            holidaySource = prefs.holidaySource,
            holidayCustomMirror = prefs.holidayCustomMirror,
            classNotify = prefs.classNotifyEnabled,
            lunchBreakSlotOverride = prefs.lunchBreakSlot,
            ui = prefs.uiPrefs,
            sync = SyncStatus(autoSync = prefs.autoSync, lastSyncAt = prefs.lastSyncAt),
        )
        reloadHolidays()
        recomputeWeeks()
    }

    /**
     * 读取课表库。没有课表库时从旧版缓存迁移；课表库文件损坏时先改名留存，绝不覆盖用户数据。
     */
    private fun loadLibrary(context: Context, prefs: Prefs, store: TimetableStore): Library {
        if (store.exists()) {
            store.load()?.let { return it }
            val corrupt = java.io.File(context.filesDir, "timetables.json")
            corrupt.renameTo(java.io.File(context.filesDir, "timetables.corrupt-${System.currentTimeMillis()}.json"))
        }
        val migrated = LibraryCodec.migrateLegacy(prefs.legacyScheduleJson, prefs.legacyPlacementsJson, prefs.legacyTermStart,
            tr("我的课表", "My timetable"))
        val library = migrated ?: newLibrary(prefs.legacyTermStart)
        runCatching { store.save(library) }.onSuccess { if (migrated != null) prefs.clearLegacySchedule() }
        return library
    }

    private fun newLibrary(termStart: LocalDate? = null): Library {
        val timetable = Timetable(id = newId("t"), name = tr("我的课表", "My timetable"), termStart = termStart,
            updatedAt = System.currentTimeMillis())
        return Library(listOf(timetable), timetable.id)
    }

    /** App 进程启动时调用一次：按需更新调休数据；开着自动同步且有登录会话时在后台同步课表。 */
    fun onLaunch() {
        if (launchHandled) return
        launchHandled = true
        scope.launch {
            // Keystore 解密放在后台，不拖慢启动
            val saved = prefs.portalSession
            if (portalSession == null && saved != null) {
                portalSession = saved
                _state.update { it.copy(sync = it.sync.copy(connected = true, host = saved.source.host)) }
            }
            if (prefs.autoSync && portalSession != null) syncNow(manual = false)
        }
        scope.launch {
            recomputeWeeks()
            if (needsHolidayRefresh()) {
                fetchHolidays(silent = true)
            }
        }
    }

    // ------------------------------------------------------------------ 教务同步

    /**
     * 用保存的登录会话重新拉取整学期课表。同一时间只跑一次；失败不改本地课表。
     * [manual] 为 false（启动时自动同步）时，网络失败只记在同步状态里，不弹提示；会话过期总会提示重新登录。
     */
    fun syncNow(manual: Boolean = true) {
        if (!syncing.compareAndSet(false, true)) return
        _state.update { it.copy(sync = it.sync.copy(running = true)) }
        scope.launch {
            try {
                runSync(manual)
            } catch (e: Exception) {
                syncFailed(friendlyError(e), manual)
            } finally {
                syncing.set(false)
                _state.update { it.copy(sync = it.sync.copy(running = false)) }
            }
        }
    }

    private fun runSync(manual: Boolean) {
        val session = portalSession
            ?: return syncFailed(tr("还没有保存教务登录，请先从网页导入一次课表", "No saved portal sign-in. Import from the portal once first."), manual)
        when (val outcome = portalFetcher(session)) {
            is PortalSync.Outcome.Success -> {
                // 同步期间用户退出了登录，就不要把会话写回去
                if (portalSession === session) storeSession(session.copy(cookies = outcome.cookies.ifBlank { session.cookies }))
                val error = applySynced(session.timetableId, outcome.parsed.schedule, manual)
                if (error != null) return syncFailed(error, manual)
                val now = System.currentTimeMillis()
                prefs.lastSyncAt = now
                _state.update { it.copy(terms = outcome.parsed.terms, sync = it.sync.copy(lastSyncAt = now, error = null)) }
            }
            PortalSync.Outcome.Expired -> {
                if (portalSession === session) storeSession(null)
                syncFailed(tr("教务登录已过期，请重新打开教务网页登录并导入", "Portal sign-in expired. Sign in on the portal and import again."), manual = true)
            }
            is PortalSync.Outcome.Failed -> syncFailed(outcome.message, manual)
        }
    }

    private fun syncFailed(message: String, manual: Boolean) {
        _state.update { it.copy(sync = it.sync.copy(error = message)) }
        if (manual) pushMessage(message)
    }

    /**
     * 把同步结果合并进绑定的课表。返回错误文案；null 表示成功。
     * 内容没变时只更新抓取时间，不进撤销历史，重复同步不会产生任何改动。
     */
    private fun applySynced(id: String, imported: Schedule, manual: Boolean): String? {
        var error: String? = null
        var changed = false
        _state.update { current ->
            error = null
            changed = false
            val table = current.library.timetables.firstOrNull { it.id == id }
                ?: return@update current.also { error = tr("同步绑定的课表已被删除，请重新从网页导入", "The synced timetable was deleted. Import from the portal again.") }
            if (imported.term.isNotBlank() && table.schedule.term.isNotBlank() && imported.term != table.schedule.term) {
                return@update current.also {
                    error = tr("教务返回的是 ${imported.termLabel.ifBlank { imported.term }}，与「${table.name}」不是同一学期，未改动",
                        "The portal returned ${imported.termLabel.ifBlank { imported.term }}, a different term from \"${table.name}\". Nothing was changed.")
                }
            }
            val merged = TimetableEdits.replaceImported(table, imported)
            if (merged.copy(schedule = merged.schedule.copy(fetchedAt = table.schedule.fetchedAt)) == table) {
                return@update current.copy(library = current.library.replace(merged))
                    .withMessage(if (manual) tr("课表已是最新", "Timetable is up to date") else null, null)
            }
            changed = true
            val diff = ImportDiff.of(table.courses, imported.sanitized().withCourseIds().courses)
            val active = current.library.active?.id == id
            current.copy(
                library = current.library.replace(merged.copy(updatedAt = System.currentTimeMillis())),
                history = if (active) current.history.record(tr("同步课表", "Sync timetable"), table) else current.history,
                phase = if (active && merged.courses.isNotEmpty()) Phase.Ready else current.phase,
            ).withMessage(tr("已同步「${table.name}」：新增 ${diff.added} · 移除 ${diff.removed}", "Synced \"${table.name}\": ${diff.added} added · ${diff.removed} removed"),
                if (active) MessageAction.Undo else null)
        }
        if (error == null) persist()
        if (changed) recomputeWeeks()
        return error
    }

    private fun storeSession(session: PortalSession?) {
        portalSession = session
        prefs.portalSession = session
        _state.update { it.copy(sync = it.sync.copy(connected = session != null, host = session?.source?.host.orEmpty())) }
    }

    /** 网页导入成功后记住登录会话，绑定到刚导入的课表。只接受 HTTPS 站点。 */
    private fun rememberSession(session: PortalSession?, timetableId: String) {
        if (session == null || !session.source.isSecure || session.cookies.isBlank()) return
        storeSession(session.copy(timetableId = timetableId))
        if (prefs.portalSession == null) {
            pushMessage(tr("本机无法加密保存登录状态，重启 App 后需要重新登录", "This device cannot store the sign-in securely; you will need to sign in again after restarting."))
        }
    }

    /** 打开教务网页时用于恢复登录：只返回同一站点保存的 Cookie。 */
    fun savedCookiesFor(url: String): String? =
        portalSession?.takeIf { PortalSource(url).host == it.source.host }?.cookies

    fun setAutoSync(enabled: Boolean) {
        prefs.autoSync = enabled
        _state.update { it.copy(sync = it.sync.copy(autoSync = enabled)) }
    }

    /** 删除本机保存的教务登录会话（WebView 里的 Cookie 由界面层一并清除）。 */
    fun forgetPortalSession() {
        storeSession(null)
        _state.update { it.copy(sync = it.sync.copy(error = null)) }
        pushMessage(tr("已退出教务登录", "Signed out of the portal"))
    }

    // ------------------------------------------------------------------ 课表编辑

    /**
     * 对当前课表执行一次编辑。成功时记录撤销历史、保存并提示；失败时返回拒绝原因，课表不变。
     * [label] 会出现在「已撤销：xxx」之类的提示中。
     */
    fun edit(label: String, notify: Boolean = true, op: (Timetable) -> EditResult): Rejection? {
        var rejection: Rejection? = null
        var changed = false
        _state.update { current ->
            rejection = null
            changed = false
            val active = current.timetable ?: return@update current.also { rejection = Rejection.NotFound }
            when (val result = op(active)) {
                is EditResult.Rejected -> current.also { rejection = result.reason }
                is EditResult.Ok -> if (result.timetable == active) current else {
                    changed = true
                    val updated = result.timetable.copy(updatedAt = System.currentTimeMillis())
                    current.copy(
                        library = current.library.replace(updated),
                        history = current.history.record(label, active),
                        phase = if (updated.courses.isNotEmpty()) Phase.Ready else current.phase,
                    ).withMessage(if (notify) label else null, MessageAction.Undo)
                }
            }
        }
        if (changed) { persist(); recomputeWeeks() }
        return rejection
    }

    fun undo() = travel(undo = true)

    fun redo() = travel(undo = false)

    private fun travel(undo: Boolean) {
        var moved = false
        _state.update { current ->
            val active = current.timetable ?: return@update current
            val label = (if (undo) current.history.undoLabel else current.history.redoLabel) ?: return@update current
            val (target, history) = (if (undo) current.history.undo(active) else current.history.redo(active)) ?: return@update current
            moved = true
            current.copy(library = current.library.replace(target), history = history)
                .withMessage(if (undo) tr("已撤销：$label", "Undone: $label") else tr("已重做：$label", "Redone: $label"), null)
        }
        if (moved) { persist(); recomputeWeeks() }
    }

    private fun AppState.withMessage(text: String?, action: MessageAction?): AppState =
        if (text == null) this else copy(message = text, messageAction = action, messageSeq = messageSeq + 1)

    private fun persist() {
        scope.launch(diskDispatcher) {
            val library = _state.value.library
            try {
                store?.save(library)
            } catch (e: Exception) {
                pushMessage(tr("保存失败：${e.message.orEmpty()}", "Could not save: ${e.message.orEmpty()}"))
            }
        }
    }

    /** 不进入撤销历史的课表级修改（开学日期、名称等）。 */
    private fun updateTimetable(id: String, transform: (Timetable) -> Timetable) {
        _state.update { current ->
            val table = current.library.timetables.firstOrNull { it.id == id } ?: return@update current
            current.copy(library = current.library.replace(transform(table).copy(updatedAt = System.currentTimeMillis())))
        }
        persist()
        recomputeWeeks()
    }

    /** [session]：网页导入时的登录会话（timetableId 留空），导入成功后绑定到导入的课表，供之后自动同步。 */
    suspend fun saveImport(parsed: KbParser.Parsed, baseUrl: String, mode: ImportMode = ImportMode.UpdateActive, session: PortalSession? = null) =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            if (baseUrl.isNotBlank()) prefs.jwxtBaseUrl = baseUrl
            val imported = parsed.schedule
            if (mode == ImportMode.NewTimetable || _state.value.timetable == null) {
                val table = Timetable(id = newId("t"), name = imported.termLabel.ifBlank { tr("新课表", "New timetable") },
                    schedule = imported.sanitized().withCourseIds(), updatedAt = System.currentTimeMillis())
                _state.update {
                    it.copy(library = Library(it.library.timetables + table, table.id), history = History(), terms = parsed.terms,
                        jwxtBaseUrl = prefs.jwxtBaseUrl, phase = Phase.Ready, selectedWeekTouched = false)
                }
                persist()
                recomputeWeeks()
                pushMessage(tr("已导入为新课表", "Imported as a new timetable"))
                rememberSession(session, table.id)
            } else {
                edit(tr("导入课表", "Import timetable")) { EditResult.Ok(TimetableEdits.replaceImported(it, imported)) }
                _state.update { it.copy(terms = parsed.terms, jwxtBaseUrl = prefs.jwxtBaseUrl, phase = Phase.Ready) }
                _state.value.timetable?.let { rememberSession(session, it.id) }
            }
            if (session != null) {
                prefs.lastSyncAt = System.currentTimeMillis()
                _state.update { it.copy(sync = it.sync.copy(lastSyncAt = prefs.lastSyncAt, error = null)) }
            }
        }

    // ------------------------------------------------------------------ 多课表管理

    fun switchTimetable(id: String) {
        _state.update { current ->
            if (current.library.timetables.none { it.id == id } || current.library.activeId == id) return@update current
            val library = current.library.copy(activeId = id)
            current.copy(library = library, history = History(), selectedWeekTouched = false,
                phase = if (library.active?.courses?.isNotEmpty() == true) Phase.Ready else Phase.LoggedOut)
        }
        persist()
        recomputeWeeks()
    }

    fun createTimetable(name: String, copyFrom: String? = null) {
        _state.update { current ->
            val source = current.library.timetables.firstOrNull { it.id == copyFrom }
            val table = source?.copy(id = newId("t"), name = name, updatedAt = System.currentTimeMillis())
                ?: Timetable(id = newId("t"), name = name, termStart = current.termStart, updatedAt = System.currentTimeMillis())
            current.copy(library = Library(current.library.timetables + table, table.id), history = History(),
                selectedWeekTouched = false, phase = if (table.courses.isNotEmpty()) Phase.Ready else Phase.LoggedOut)
        }
        persist()
        recomputeWeeks()
    }

    fun renameTimetable(id: String, name: String) {
        val trimmed = name.trim().take(60)
        if (trimmed.isNotEmpty()) updateTimetable(id) { it.copy(name = trimmed) }
    }

    /** 删除一张课表；删掉最后一张时自动建一张空白课表。 */
    fun deleteTimetable(id: String) {
        _state.update { current ->
            val remaining = current.library.timetables.filterNot { it.id == id }
            val library = if (remaining.isEmpty()) newLibrary() else
                Library(remaining, if (current.library.activeId == id) remaining.first().id else current.library.activeId)
            current.copy(library = library, history = if (current.library.activeId == id) History() else current.history,
                phase = if (library.active?.courses?.isNotEmpty() == true) Phase.Ready else Phase.LoggedOut)
        }
        // 同步绑定的课表没了，登录会话也不再保留
        if (portalSession?.timetableId == id) storeSession(null)
        persist()
        recomputeWeeks()
    }

    // ------------------------------------------------------------------ 备份

    /** 导出全部课表和个性化设置为 JSON 文本。 */
    fun exportBackup(): String = LibraryCodec.encode(_state.value.library, _state.value.ui.toJson())

    /** 从备份恢复：校验通过后整体替换课表库；失败时抛出带可读信息的异常，现有数据不受影响。 */
    fun restoreBackup(text: String) {
        val (library, settings) = LibraryCodec.decode(text)
        val ui = UiPrefs.fromJson(settings, _state.value.ui)
        prefs.uiPrefs = ui
        _state.update {
            it.copy(library = library, ui = ui, history = History(), selectedWeekTouched = false,
                phase = if (library.active?.courses?.isNotEmpty() == true) Phase.Ready else Phase.LoggedOut)
        }
        persist()
        recomputeWeeks()
        pushMessage(tr("已从备份恢复 ${library.timetables.size} 张课表", "Restored ${library.timetables.size} timetable(s)"))
    }

    // ------------------------------------------------------------------ 个性化

    fun updateUi(transform: (UiPrefs) -> UiPrefs) {
        _state.update { current ->
            val updated = transform(current.ui)
            prefs.uiPrefs = updated
            current.copy(ui = updated)
        }
    }

    fun resetUi() {
        updateUi { UiPrefs() }
        pushMessage(tr("已恢复默认外观", "Appearance reset to defaults"))
    }

    /** 手动刷新调休数据。 */
    fun refreshHolidays() {
        scope.launch { fetchHolidays(silent = false) }
    }

    private suspend fun fetchHolidays(silent: Boolean) {
        holidayMutex.withLock {
            try {
                val region = prefs.holidayRegion
                val source = prefs.holidaySource
                val customMirror = prefs.holidayCustomMirror
                val termStart = _state.value.termStart
                val termName = _state.value.term
                val data = HolidayClient().fetchMerged(
                    region = region,
                    source = source,
                    customBaseUrl = customMirror,
                    termStart = termStart,
                    termName = termName,
                    termYear = termStart?.year,
                )
                prefs.holidayJson = data.toJson().toString()
                prefs.holidayFetchedAt = data.fetchedAt
                _state.update { it.copy(holidayFetchedAt = data.fetchedAt) }
                reloadHolidays()
                if (!silent) {
                    pushMessage(tr("节假日数据已更新（${data.source}）", "Holiday data updated (${data.source})"))
                }
            } catch (t: Throwable) {
                reloadHolidays()
                if (!silent) pushMessage(friendlyError(t))
            }
        }
    }

    private fun needsHolidayRefresh(): Boolean {
        val cached = HolidayYear.parse(prefs.holidayJson) ?: return true
        if (cached.days.isEmpty()) return true
        val today = LocalDate.now()
        // 若缓存中完全没有当前公历年份的任何日期，说明跨年了需要刷新
        if (cached.days.keys.none { it.year == today.year }) return true
        val ageDays = (System.currentTimeMillis() - prefs.holidayFetchedAt) / 86_400_000L
        // 10 月以后国务院陆续发布次年安排，若次年尚未获取，将刷新频次提高到 7 天一次
        val nextYearKnown = cached.days.keys.any { it.year == today.year + 1 }
        if (today.monthValue >= 10 && !nextYearKnown) return ageDays > 7
        return ageDays > 30
    }

    /** 把全国放假数据和用户手动添加的合并进状态，并重算调休补课推断。 */
    private fun reloadHolidays() {
        val overrides = HolidayOverride.parseList(prefs.holidayOverridesJson)
        val base = HolidayYear.parse(prefs.holidayJson)
        val effectiveYear = base?.year ?: _state.value.termStart?.year ?: LocalDate.now().year
        val merged = mergeHolidays(base, overrides, effectiveYear)
        val guesses = merged?.let { MakeupGuesser.guess(it.days) } ?: emptyMap()
        val makeup = parseMakeupOverrides(prefs.makeupOverridesJson)
        _state.update {
            it.copy(
                holidays = merged,
                holidayOverrides = overrides,
                makeupGuesses = guesses,
                makeupOverrides = makeup,
            )
        }
    }

    /** 手动指定某个调休上班日补哪天的课；[dayOfWeek] 传 0 表示不补课。 */
    fun setMakeupMapping(date: LocalDate, dayOfWeek: Int) {
        val updated = _state.value.makeupOverrides + (date to dayOfWeek)
        prefs.makeupOverridesJson = serializeMakeupOverrides(updated)
        _state.update { it.copy(makeupOverrides = updated) }
    }

    /** 恢复成自动推断。 */
    fun clearMakeupMapping(date: LocalDate) {
        val updated = _state.value.makeupOverrides - date
        prefs.makeupOverridesJson = serializeMakeupOverrides(updated)
        _state.update { it.copy(makeupOverrides = updated) }
    }

    private fun parseMakeupOverrides(json: String?): Map<LocalDate, Int> = try {
        val obj = json?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
        val out = linkedMapOf<LocalDate, Int>()
        obj?.keys()?.forEach { key ->
            val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@forEach
            out[date] = obj.optInt(key, 0)
        }
        out
    } catch (t: Throwable) {
        emptyMap()
    }

    private fun serializeMakeupOverrides(map: Map<LocalDate, Int>): String =
        JSONObject().apply { map.forEach { (date, day) -> put(date.toString(), day) } }.toString()

    fun addHolidayOverride(date: LocalDate, name: String, isOffDay: Boolean) {
        val list = HolidayOverride.parseList(prefs.holidayOverridesJson)
            .filterNot { it.date == date } + HolidayOverride(date, name, isOffDay)
        prefs.holidayOverridesJson = HolidayOverride.listToJson(list.sortedBy { it.date })
        reloadHolidays()
    }

    fun removeHolidayOverride(date: LocalDate) {
        val list = HolidayOverride.parseList(prefs.holidayOverridesJson).filterNot { it.date == date }
        prefs.holidayOverridesJson = HolidayOverride.listToJson(list)
        reloadHolidays()
    }

    fun setHolidayRegion(region: HolidayRegion) {
        if (prefs.holidayRegion == region && prefs.holidayJson != null) return
        prefs.holidayRegion = region
        prefs.holidayJson = null
        prefs.holidayFetchedAt = 0L
        _state.update {
            it.copy(
                holidayRegion = region,
                holidayFetchedAt = 0L,
            )
        }
        scope.launch { fetchHolidays(silent = false) }
    }

    fun setHolidaySource(source: HolidaySource) {
        if (prefs.holidaySource == source && prefs.holidayJson != null) return
        prefs.holidaySource = source
        _state.update {
            it.copy(holidaySource = source)
        }
        scope.launch { fetchHolidays(silent = false) }
    }

    fun setHolidayCustomMirror(mirror: String) {
        val trimmed = mirror.trim()
        if (prefs.holidayCustomMirror == trimmed && prefs.holidaySource == HolidaySource.CUSTOM && prefs.holidayJson != null) return
        prefs.holidayCustomMirror = trimmed
        prefs.holidaySource = HolidaySource.CUSTOM
        _state.update {
            it.copy(
                holidaySource = HolidaySource.CUSTOM,
                holidayCustomMirror = trimmed,
            )
        }
        scope.launch { fetchHolidays(silent = false) }
    }

    fun selectWeek(week: Int) {
        _state.update { it.copy(selectedWeek = week.coerceIn(1, it.maxWeek), selectedWeekTouched = true) }
    }

    fun backToCurrentWeek() {
        _state.update { it.copy(selectedWeek = it.currentWeek, selectedWeekTouched = false) }
    }

    fun setJwxtBaseUrl(url: String) {
        val trimmed = url.trim()
        prefs.jwxtBaseUrl = trimmed
        _state.update { it.copy(jwxtBaseUrl = trimmed) }
    }

    fun importScheduleConfig(jsonStr: String): Boolean {
        val ok = ClassTimes.importJson(jsonStr)
        if (ok) {
            prefs.scheduleConfigJson = jsonStr
            _state.update {
                it.copy(
                    scheduleConfigName = ClassTimes.configName,
                    campus = Campus.Default,
                    building = ClassTimes.defaultBuilding,
                    message = tr("已导入作息表：${ClassTimes.configName}", "Schedule imported: ${ClassTimes.configName}"),
                    messageSeq = it.messageSeq + 1,
                )
            }
        }
        return ok
    }

    fun resetScheduleConfig() {
        ClassTimes.resetToDefault()
        prefs.scheduleConfigJson = null
        prefs.lunchBreakSlot = 0
        _state.update {
            it.copy(
                scheduleConfigName = ClassTimes.configName,
                campus = Campus.Default,
                building = ClassTimes.defaultBuilding,
                lunchBreakSlotOverride = 0,
                message = tr("已恢复标准作息", "Standard schedule restored"),
                messageSeq = it.messageSeq + 1,
            )
        }
    }

    fun updatePeriodTime(schemeId: String, slotIndex: Int, newStart: String, newEnd: String) {
        ClassTimes.updatePeriod(schemeId, slotIndex, newStart, newEnd)
        prefs.scheduleConfigJson = ClassTimes.exportJson()
        _state.update {
            it.copy(
                message = tr("已更新节次时间", "Period times updated"),
                messageSeq = it.messageSeq + 1,
            )
        }
    }

    fun saveScheme(
        schemeId: String,
        label: String,
        campus: String,
        periods: List<ClockTime>,
        isDefault: Boolean = false,
    ) {
        ClassTimes.saveScheme(schemeId, label, campus, periods, isDefault)
        prefs.scheduleConfigJson = ClassTimes.exportJson()
        _state.update {
            it.copy(
                scheduleConfigName = ClassTimes.configName,
                campus = Campus.Default,
                building = ClassTimes.defaultBuilding,
                message = tr("已保存作息方案：$label", "Schedule saved: $label"),
                messageSeq = it.messageSeq + 1,
            )
        }
    }

    fun deleteScheme(schemeId: String) {
        ClassTimes.deleteScheme(schemeId)
        prefs.scheduleConfigJson = ClassTimes.exportJson()
        _state.update {
            it.copy(
                scheduleConfigName = ClassTimes.configName,
                campus = Campus.Default,
                building = ClassTimes.defaultBuilding,
                message = tr("已删除作息方案", "Schedule deleted"),
                messageSeq = it.messageSeq + 1,
            )
        }
    }

    /** 设置开学第一周的周一，之后当前周次自动推算。 */
    fun setTermStart(date: LocalDate) {
        val id = _state.value.library.active?.id ?: return
        updateTimetable(id) { it.copy(termStart = mondayOf(date)) }
    }

    fun setCampus(campus: Campus) {
        prefs.campus = campus
        val building = prefs.building?.takeIf { it.campus == campus.label } ?: campus.defaultBuilding
        prefs.building = building
        _state.update { it.copy(campus = campus, building = building) }
    }

    fun setBuilding(building: CampusBuilding) {
        prefs.building = building
        _state.update { it.copy(building = building) }
    }

    /** 手动校准某个楼栋用哪套上课时间。 */
    fun setBuildingScheme(key: String, scheme: CampusBuilding) {
        val updated = _state.value.buildingSchemes + (key to scheme)
        prefs.buildingSchemesJson = serializeBuildingSchemes(updated)
        _state.update { it.copy(buildingSchemes = updated) }
    }

    fun clearBuildingScheme(key: String) {
        val updated = _state.value.buildingSchemes - key
        prefs.buildingSchemesJson = serializeBuildingSchemes(updated)
        _state.update { it.copy(buildingSchemes = updated) }
    }

    fun setWeekendMode(mode: WeekendMode) = updateUi { it.copy(weekendMode = mode) }

    /** 开启 / 关闭上课实时通知。 */
    fun setClassNotify(enabled: Boolean) {
        prefs.classNotifyEnabled = enabled
        _state.update { it.copy(classNotify = enabled) }
    }

    /** 设置中午时段 / 午休开始节次（0 表示自动跟随相差最大的两节）。 */
    fun setLunchBreakSlot(slot: Int) {
        prefs.lunchBreakSlot = slot
        _state.update { it.copy(lunchBreakSlotOverride = slot) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null, messageAction = null) }
    }

    /** 显示一条提示（界面层的校验反馈等）。 */
    fun notify(text: String) = pushMessage(text)

    private fun pushMessage(text: String) {
        _state.update { it.copy(message = text, messageAction = null, messageSeq = it.messageSeq + 1) }
    }

    private fun recomputeWeeks() {
        val today = LocalDate.now()
        _state.update { current ->
            val start = current.termStart
            val weekNumber = if (start == null) {
                1
            } else {
                ChronoUnit.WEEKS.between(mondayOf(start), mondayOf(today)).toInt() + 1
            }
            val maxWeek = (current.timetable?.weekCount ?: 18).coerceAtLeast(1)
            val clamped = weekNumber.coerceIn(1, maxWeek)
            current.copy(
                currentWeek = clamped,
                selectedWeek = if (current.selectedWeekTouched) current.selectedWeek.coerceIn(1, maxOf(maxWeek, clamped)) else clamped,
            )
        }
    }

    private fun mondayOf(date: LocalDate): LocalDate =
        date.minusDays((date.dayOfWeek.value - 1).toLong())

    private fun parseBuildingSchemes(json: String?): Map<String, CampusBuilding> = try {
        val obj = json?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
        val out = linkedMapOf<String, CampusBuilding>()
        obj?.keys()?.forEach { key ->
            val name = obj.optString(key)
            CampusBuilding.entries.firstOrNull { it.name == name }?.let { out[key] = it }
        }
        out
    } catch (t: Throwable) {
        emptyMap()
    }

    private fun serializeBuildingSchemes(map: Map<String, CampusBuilding>): String =
        JSONObject().apply { map.forEach { (key, value) -> put(key, value.name) } }.toString()

    private fun friendlyError(t: Throwable): String = when (t) {
        is ParseException -> t.message ?: tr("解析失败", "Parsing failed")
        is UnknownHostException -> tr("网络不可用，请检查网络连接", "Network unavailable. Check your connection.")
        is SocketTimeoutException -> tr("连接超时，请稍后重试", "Connection timed out. Try again later.")
        else -> t.message?.takeIf { it.isNotBlank() } ?: tr("网络异常，请稍后重试", "Network error. Try again later.")
    }
}
