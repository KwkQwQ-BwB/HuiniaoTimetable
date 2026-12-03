package com.irvingwu.huiniaotable.data

/** 调课 / 编辑操作的作用范围。 */
enum class EditScope { ThisWeek, AllWeeks }

/** 编辑被拒绝的原因，界面据此给出反馈。 */
enum class Rejection { NotFound, OutOfBounds, Conflict }

sealed interface EditResult {
    data class Ok(val timetable: Timetable) : EditResult
    data class Rejected(val reason: Rejection) : EditResult
}

/**
 * 课表的全部编辑操作。都是纯函数：校验 → 返回新课表，或返回拒绝原因。
 *
 * 约定：网格上的拖动 / 调整时长默认只影响这一次课（[EditScope.ThisWeek]，以调课记录保存），
 * 选择「每周」时直接修改课程本身，所有未单独调整过的周一起变化。
 */
object TimetableEdits {

    /** 某周某天的 [start, start+span) 是否能放下（不越界、且不与 [ignore] 之外的课重叠）。 */
    fun fits(timetable: Timetable, week: Int, day: Int, start: Int, span: Int, ignore: Set<OccurrenceKey> = emptySet()): Rejection? {
        if (day !in 1..7 || start < 1 || span < 1 || start + span - 1 > timetable.periodCount) return Rejection.OutOfBounds
        if (week !in 1..Timetable.MAX_WEEKS) return Rejection.OutOfBounds
        val end = start + span - 1
        val clash = timetable.occurrencesInWeek(week).any {
            it.key !in ignore && it.day == day && it.startSlot <= end && start <= it.endSlot
        }
        return if (clash) Rejection.Conflict else null
    }

    fun move(timetable: Timetable, key: OccurrenceKey, week: Int, day: Int, start: Int, scope: EditScope): EditResult {
        val occurrence = timetable.occurrence(key) ?: return EditResult.Rejected(Rejection.NotFound)
        return when (scope) {
            EditScope.ThisWeek -> place(timetable, key, week, day, start, occurrence.span)
            EditScope.AllWeeks -> {
                // 已单独调过的那次课不代表整门课的规律，只移动它自己
                if (occurrence.moved || week != occurrence.week) return place(timetable, key, week, day, start, occurrence.span)
                if (start < 1 || start + occurrence.span - 1 > timetable.periodCount) return EditResult.Rejected(Rejection.OutOfBounds)
                updateSeries(timetable, occurrence.course.copy(dayOfWeek = day, startSlot = start, endSlot = start + occurrence.span - 1))
            }
        }
    }

    fun resize(timetable: Timetable, key: OccurrenceKey, span: Int, scope: EditScope): EditResult {
        val occurrence = timetable.occurrence(key) ?: return EditResult.Rejected(Rejection.NotFound)
        if (span == occurrence.span) return EditResult.Ok(timetable)
        return when (scope) {
            EditScope.ThisWeek -> place(timetable, key, occurrence.week, occurrence.day, occurrence.startSlot, span)
            EditScope.AllWeeks -> if (occurrence.moved) {
                place(timetable, key, occurrence.week, occurrence.day, occurrence.startSlot, span)
            } else {
                if (span < 1 || occurrence.course.startSlot + span - 1 > timetable.periodCount) return EditResult.Rejected(Rejection.OutOfBounds)
                updateSeries(timetable, occurrence.course.copy(endSlot = occurrence.course.startSlot + span - 1))
            }
        }
    }

    /** 把一次课放到指定位置；恰好回到原始位置时直接删除调课记录。 */
    private fun place(timetable: Timetable, key: OccurrenceKey, week: Int, day: Int, start: Int, span: Int): EditResult {
        fits(timetable, week, day, start, span, ignore = setOf(key))?.let { return EditResult.Rejected(it) }
        val course = timetable.course(key.courseId) ?: return EditResult.Rejected(Rejection.NotFound)
        val isBase = week == key.originWeek && day == course.dayOfWeek && start == course.startSlot && span == course.span &&
            key.originWeek in timetable.baseWeeksOf(course)
        val overrides = if (isBase) timetable.overrides - key else timetable.overrides + (key to Override.Moved(week, day, start, span))
        return EditResult.Ok(timetable.copy(overrides = overrides))
    }

    /**
     * 修改整门课（星期、节次、周次、名称等）。只校验越界与「没单独调过的周」里的冲突。
     * 去掉的教学周，其调课记录随之删除。
     */
    fun updateSeries(timetable: Timetable, updated: Course, checkConflicts: Boolean = true): EditResult {
        val old = timetable.course(updated.id) ?: return EditResult.Rejected(Rejection.NotFound)
        if (updated.dayOfWeek !in 1..7 || updated.startSlot < 1 || updated.endSlot < updated.startSlot ||
            updated.endSlot > Timetable.MAX_PERIODS) return EditResult.Rejected(Rejection.OutOfBounds)
        val grown = growPeriods(timetable, updated.endSlot)
        val replaced = grown.copy(schedule = grown.schedule.copy(courses = grown.courses.map { if (it.id == updated.id) updated.copy(rowIndex = updated.startSlot - 1) else it }))
        if (checkConflicts && (old.dayOfWeek != updated.dayOfWeek || old.startSlot != updated.startSlot || old.endSlot != updated.endSlot || old.weeks != updated.weeks)) {
            val clash = replaced.baseWeeksOf(updated).any { week ->
                val mine = replaced.occurrencesInWeek(week).filter { it.course.id == updated.id && !it.moved }
                mine.isNotEmpty() && fits(replaced, week, updated.dayOfWeek, updated.startSlot, updated.span,
                    ignore = mine.mapTo(HashSet()) { it.key }) == Rejection.Conflict
            }
            if (clash) return EditResult.Rejected(Rejection.Conflict)
        }
        val removedWeeks = timetable.baseWeeksOf(old).toSet() - replaced.baseWeeksOf(updated).toSet()
        val overrides = replaced.overrides.filterKeys { key ->
            key.courseId != updated.id || key.originWeek !in removedWeeks
        }.mapValues { (key, value) ->
            if (key.courseId == updated.id && value is Override.Moved && value.startSlot + value.span - 1 > replaced.periodCount) {
                value.copy(span = replaced.periodCount - value.startSlot + 1)
            } else value
        }
        return EditResult.Ok(replaced.copy(overrides = overrides))
    }

    /** 新增课程（手动建课 / 复制）。冲突只提示不拒绝，由界面决定。 */
    fun add(timetable: Timetable, course: Course): EditResult {
        if (course.name.isBlank() || course.dayOfWeek !in 1..7 || course.startSlot < 1 || course.endSlot < course.startSlot ||
            course.endSlot > Timetable.MAX_PERIODS) return EditResult.Rejected(Rejection.OutOfBounds)
        val id = course.id.takeIf { it.isNotBlank() && timetable.course(it) == null } ?: newId("m")
        val grown = growPeriods(timetable, course.endSlot)
        val added = course.copy(id = id, rowIndex = course.startSlot - 1)
        val lastWeek = maxOf(grown.schedule.lastTeachingWeek, added.weeks.maxOrNull() ?: 0)
        return EditResult.Ok(grown.copy(schedule = grown.schedule.copy(courses = grown.courses + added, lastTeachingWeek = lastWeek)))
    }

    /** 复制一门课到另一个位置，周次与其它信息保持不变。 */
    fun duplicate(timetable: Timetable, key: OccurrenceKey, week: Int, day: Int, start: Int, scope: EditScope): EditResult {
        val occurrence = timetable.occurrence(key) ?: return EditResult.Rejected(Rejection.NotFound)
        fits(timetable, week, day, start, occurrence.span)?.let { return EditResult.Rejected(it) }
        val source = occurrence.course
        val weeks = if (scope == EditScope.ThisWeek) listOf(week) else source.weeks
        if (scope == EditScope.AllWeeks) {
            val clash = (weeks.ifEmpty { (1..timetable.weekCount).toList() }).any { fits(timetable, it, day, start, occurrence.span) == Rejection.Conflict }
            if (clash) return EditResult.Rejected(Rejection.Conflict)
        }
        return add(timetable, source.copy(id = "", dayOfWeek = day, startSlot = start, endSlot = start + occurrence.span - 1,
            weeks = weeks, manual = true))
    }

    /** 本周这次课停上（不影响其它周）。 */
    fun cancel(timetable: Timetable, keys: Collection<OccurrenceKey>): EditResult {
        if (keys.isEmpty() || keys.any { timetable.course(it.courseId) == null }) return EditResult.Rejected(Rejection.NotFound)
        return EditResult.Ok(timetable.copy(overrides = timetable.overrides + keys.associateWith { Override.Cancelled }))
    }

    fun delete(timetable: Timetable, courseIds: Collection<String>): EditResult {
        val ids = courseIds.toSet()
        if (ids.isEmpty() || ids.none { timetable.course(it) != null }) return EditResult.Rejected(Rejection.NotFound)
        return EditResult.Ok(timetable.copy(
            schedule = timetable.schedule.copy(courses = timetable.courses.filterNot { it.id in ids }),
            overrides = timetable.overrides.filterKeys { it.courseId !in ids },
        ))
    }

    fun recolor(timetable: Timetable, courseIds: Collection<String>, color: Int?): EditResult {
        val ids = courseIds.toSet()
        // 同名课程共享颜色，避免同一门课在不同时段颜色不一致
        val names = timetable.courses.filter { it.id in ids }.mapTo(HashSet()) { it.name }
        if (names.isEmpty()) return EditResult.Rejected(Rejection.NotFound)
        return EditResult.Ok(timetable.copy(schedule = timetable.schedule.copy(
            courses = timetable.courses.map { if (it.name in names) it.copy(color = color) else it })))
    }

    /** 恢复某次课 / 某门课 / 全部课的原始安排。 */
    fun restore(timetable: Timetable, key: OccurrenceKey): EditResult =
        EditResult.Ok(timetable.copy(overrides = timetable.overrides - key))

    fun resetCourse(timetable: Timetable, courseId: String): EditResult =
        EditResult.Ok(timetable.copy(overrides = timetable.overrides.filterKeys { it.courseId != courseId }))

    fun resetAll(timetable: Timetable): EditResult = EditResult.Ok(timetable.copy(overrides = emptyMap()))

    /**
     * 用新导入的教务数据替换课表：手动添加的课程保留；仍存在的课程（id 相同）的调课记录和自定义颜色保留。
     */
    fun replaceImported(timetable: Timetable, imported: Schedule): Timetable {
        val fresh = imported.sanitized().withCourseIds()
        val previous = timetable.courses.associateBy { it.id }
        val manual = timetable.courses.filter { it.manual }
        val importedCourses = adoptIds(timetable.courses, fresh.courses).map { course ->
            // 颜色、备注是用户自己加的；教务没给课程属性时保留用户填写的，不清空也不猜
            previous[course.id]?.let { old -> course.copy(color = old.color, note = old.note, attribute = course.attribute ?: old.attribute) } ?: course
        }
        val usedIds = importedCourses.mapTo(HashSet()) { it.id }
        val merged = importedCourses + manual.filter { it.id !in usedIds }
        val ids = merged.mapTo(HashSet()) { it.id }
        val periods = maxOf(fresh.slotRows.size, merged.maxOfOrNull { it.endSlot } ?: 0).coerceIn(1, Timetable.MAX_PERIODS)
        return timetable.copy(
            schedule = fresh.copy(courses = merged, slotRows = (1..periods).map { SlotRow(it.toString(), it, it) },
                lastTeachingWeek = maxOf(fresh.lastTeachingWeek, manual.maxOfOrNull { it.weeks.maxOrNull() ?: 0 } ?: 0)),
            overrides = timetable.overrides.filterKeys { it.courseId in ids },
        )
    }

    /**
     * 让重新导入的课程沿用旧 id，调课记录才不会丢：先按稳定 id 对上；对不上的再按「课程名 + 星期 + 节次 + 周次」
     * 一对一匹配（解析规则修正后教师、教室等字段变了，稳定 id 也会变）。
     */
    internal fun adoptIds(current: List<Course>, imported: List<Course>): List<Course> {
        val currentIds = current.mapTo(HashSet()) { it.id }
        val importedIds = imported.mapTo(HashSet()) { it.id }
        fun slot(c: Course) = listOf(c.name, c.dayOfWeek, c.startSlot, c.endSlot, c.weeks.sorted())
        val orphans = current.filter { !it.manual && it.id !in importedIds }.groupBy(::slot)
        val newcomers = imported.filter { it.id !in currentIds }.groupBy(::slot)
        return imported.map { course ->
            val old = orphans[slot(course)]?.singleOrNull()
            if (old != null && course.id !in currentIds && newcomers[slot(course)]?.size == 1) course.copy(id = old.id) else course
        }
    }

    fun setPeriodCount(timetable: Timetable, count: Int): EditResult {
        val needed = timetable.courses.maxOfOrNull { it.endSlot } ?: 1
        val movedEnd = timetable.overrides.values.maxOfOrNull { (it as? Override.Moved)?.let { m -> m.startSlot + m.span - 1 } ?: 0 } ?: 0
        if (count !in maxOf(needed, movedEnd, 1)..Timetable.MAX_PERIODS) return EditResult.Rejected(Rejection.OutOfBounds)
        return EditResult.Ok(timetable.copy(schedule = timetable.schedule.copy(slotRows = (1..count).map { SlotRow(it.toString(), it, it) })))
    }

    fun setWeekCount(timetable: Timetable, count: Int): EditResult {
        if (count !in 1..Timetable.MAX_WEEKS) return EditResult.Rejected(Rejection.OutOfBounds)
        return EditResult.Ok(timetable.copy(schedule = timetable.schedule.copy(lastTeachingWeek = count, maxWeek = maxOf(count, timetable.schedule.maxWeek))))
    }

    private fun growPeriods(timetable: Timetable, end: Int): Timetable =
        if (end <= timetable.schedule.slotRows.size) timetable
        else timetable.copy(schedule = timetable.schedule.copy(slotRows = (1..end).map { SlotRow(it.toString(), it, it) }))
}

/** 导入预览用：新数据与当前课表相比，新增 / 移除 / 不变的时段数（按稳定 id 比较）。 */
data class ImportDiff(val added: Int, val removed: Int, val kept: Int, val manualKept: Int) {
    companion object {
        fun of(current: List<Course>, imported: List<Course>): ImportDiff {
            val old = current.filterNot { it.manual }.mapTo(HashSet()) { it.id }
            val new = TimetableEdits.adoptIds(current, imported).mapTo(HashSet()) { it.id }
            return ImportDiff((new - old).size, (old - new).size, (new intersect old).size, current.count { it.manual })
        }
    }
}
