package com.irvingwu.huiniaotable.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** 某门课某个原始教学周的那一次课（调课以它为单位）。 */
data class OccurrenceKey(val courseId: String, val originWeek: Int)

/** 单次课的例外：本周停课，或换到别的周 / 星期 / 节次 / 时长。 */
sealed interface Override {
    data object Cancelled : Override
    data class Moved(val week: Int, val day: Int, val startSlot: Int, val span: Int) : Override
}

/** 应用调课后，课表上真实出现的一次课。 */
data class Occurrence(
    val course: Course,
    val originWeek: Int,
    val week: Int,
    val day: Int,
    val startSlot: Int,
    val endSlot: Int,
    val moved: Boolean,
) {
    val key: OccurrenceKey get() = OccurrenceKey(course.id, originWeek)
    val span: Int get() = endSlot - startSlot + 1

    fun overlaps(other: Occurrence): Boolean =
        week == other.week && day == other.day && startSlot <= other.endSlot && other.startSlot <= endSlot
}

/**
 * 一张课表（通常对应一个学期）：课程、开学日期和逐次调课记录。
 * 不可变；所有编辑都返回新对象，因此撤销 / 重做只需保存旧引用。
 */
data class Timetable(
    val id: String,
    val name: String,
    val schedule: Schedule = Schedule(),
    val termStart: LocalDate? = null,
    val overrides: Map<OccurrenceKey, Override> = emptyMap(),
    val updatedAt: Long = 0L,
) {
    val courses: List<Course> get() = schedule.courses

    /** 每天的节次数。 */
    val periodCount: Int
        get() = maxOf(schedule.slotRows.size, courses.maxOfOrNull { it.endSlot } ?: 0).coerceIn(1, MAX_PERIODS)

    /** 学期教学周数：取导入时识别到的最后教学周与课程、调课实际用到的最大周。 */
    val weekCount: Int
        get() = maxOf(
            schedule.lastTeachingWeek,
            courses.maxOfOrNull { it.weeks.maxOrNull() ?: 0 } ?: 0,
            overrides.values.maxOfOrNull { (it as? Override.Moved)?.week ?: 0 } ?: 0,
            1,
        ).coerceAtMost(MAX_WEEKS)

    private val courseById: Map<String, Course> by lazy { courses.associateBy { it.id } }
    private val overridesByCourse: Map<String, List<Pair<OccurrenceKey, Override>>> by lazy {
        overrides.entries.groupBy({ it.key.courseId }, { it.key to it.value })
    }

    fun course(id: String): Course? = courseById[id]

    /** 课程本来在哪些教学周上课（周次未识别时按全部周）。 */
    fun baseWeeksOf(course: Course): List<Int> = course.weeks.ifEmpty { (1..weekCount).toList() }

    /** 某周实际出现的所有课次，按星期、节次排序。 */
    fun occurrencesInWeek(week: Int): List<Occurrence> = buildList {
        for (course in courses) {
            if (course.activeIn(week) && OccurrenceKey(course.id, week) !in overrides && (course.weeks.isNotEmpty() || week <= weekCount)) {
                add(Occurrence(course, week, week, course.dayOfWeek, course.startSlot, course.endSlot, moved = false))
            }
        }
        for ((key, override) in overrides) {
            if (override !is Override.Moved || override.week != week) continue
            val course = courseById[key.courseId] ?: continue
            add(Occurrence(course, key.originWeek, override.week, override.day, override.startSlot,
                override.startSlot + override.span - 1, moved = true))
        }
    }.sortedWith(compareBy({ it.day }, { it.startSlot }, { it.course.name }))

    /** 一门课整个学期的全部课次（含调课后的位置，不含已停课的）。 */
    fun occurrencesOf(courseId: String): List<Occurrence> {
        val course = courseById[courseId] ?: return emptyList()
        val origins = (baseWeeksOf(course) + overridesByCourse[courseId].orEmpty().map { it.first.originWeek }).distinct().sorted()
        return origins.mapNotNull { occurrence(OccurrenceKey(courseId, it)) }
    }

    fun occurrence(key: OccurrenceKey): Occurrence? {
        val course = courseById[key.courseId] ?: return null
        return when (val override = overrides[key]) {
            Override.Cancelled -> null
            is Override.Moved -> Occurrence(course, key.originWeek, override.week, override.day, override.startSlot,
                override.startSlot + override.span - 1, moved = true)
            null -> if (key.originWeek in baseWeeksOf(course)) {
                Occurrence(course, key.originWeek, key.originWeek, course.dayOfWeek, course.startSlot, course.endSlot, moved = false)
            } else null
        }
    }

    /** 某周互相重叠的课次。 */
    fun conflictsInWeek(week: Int): Set<OccurrenceKey> = conflictsAmong(occurrencesInWeek(week))

    fun hasOverrides(courseId: String): Boolean = overridesByCourse[courseId].orEmpty().isNotEmpty()

    fun overridesOf(courseId: String): List<Pair<OccurrenceKey, Override>> = overridesByCourse[courseId].orEmpty()

    val changedCourseCount: Int get() = overridesByCourse.size

    companion object {
        const val MAX_PERIODS = 30
        const val MAX_WEEKS = 60
    }
}

fun conflictsAmong(occurrences: List<Occurrence>): Set<OccurrenceKey> {
    val out = mutableSetOf<OccurrenceKey>()
    occurrences.groupBy { it.week to it.day }.values.forEach { day ->
        for (i in day.indices) for (j in i + 1 until day.size) {
            if (day[i].overlaps(day[j])) { out += day[i].key; out += day[j].key }
        }
    }
    return out
}

/** 从导入时的全部字段算出稳定 id：同一份教务数据重新导入，id 不变，调课记录得以保留。 */
fun stableCourseId(legacyKey: String): String {
    var hash = -0x340d631b7bdddcdbL // FNV-1a 64 offset basis
    for (ch in legacyKey) {
        hash = hash xor ch.code.toLong()
        hash *= 0x100000001b3L
    }
    return "c" + java.lang.Long.toUnsignedString(hash, 36)
}

/** 为缺少 id 的课程补上稳定 id，并保证同一张课表内 id 唯一。 */
fun Schedule.withCourseIds(): Schedule {
    val used = mutableSetOf<String>()
    var changed = false
    val fixed = courses.map { course ->
        var id = course.id.ifBlank { stableCourseId(course.key) }
        var n = 2
        val base = id
        while (!used.add(id)) id = "$base-${n++}"
        if (id != course.id) changed = true
        course.copy(id = id)
    }
    return if (changed) copy(courses = fixed) else this
}

// ---------------------------------------------------------------- JSON

internal fun Timetable.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("termStart", termStart?.toString() ?: JSONObject.NULL)
    put("updatedAt", updatedAt)
    put("schedule", schedule.toJson())
    put("overrides", JSONArray().apply {
        overrides.forEach { (key, value) ->
            put(JSONObject().apply {
                put("course", key.courseId)
                put("origin", key.originWeek)
                when (value) {
                    Override.Cancelled -> put("cancelled", true)
                    is Override.Moved -> put("week", value.week).put("day", value.day).put("start", value.startSlot).put("span", value.span)
                }
            })
        }
    })
}

/** 解析并清洗一张课表。数据可能来自用户导入的备份文件，因此所有数值都做边界校验。 */
internal fun timetableFromJson(o: JSONObject): Timetable {
    val schedule = Schedule.fromJson(o.optJSONObject("schedule") ?: JSONObject()).sanitized().withCourseIds()
    val ids = schedule.courses.mapTo(HashSet()) { it.id }
    val overrides = LinkedHashMap<OccurrenceKey, Override>()
    o.optJSONArray("overrides")?.let { array ->
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val course = item.optString("course").takeIf { it in ids } ?: continue
            val origin = item.optInt("origin", 0).takeIf { it in 1..Timetable.MAX_WEEKS } ?: continue
            overrides[OccurrenceKey(course, origin)] = if (item.optBoolean("cancelled")) Override.Cancelled else {
                val week = item.optInt("week", 0)
                val day = item.optInt("day", 0)
                val start = item.optInt("start", 0)
                val span = item.optInt("span", 1)
                if (week !in 1..Timetable.MAX_WEEKS || day !in 1..7 || start !in 1..Timetable.MAX_PERIODS ||
                    span !in 1..Timetable.MAX_PERIODS || start + span - 1 > Timetable.MAX_PERIODS) continue
                Override.Moved(week, day, start, span)
            }
        }
    }
    return Timetable(
        id = o.optString("id").ifBlank { newId("t") },
        name = o.optString("name").trim().take(60).ifBlank { schedule.termLabel.ifBlank { "Timetable" } },
        schedule = schedule,
        termStart = o.optNullableString("termStart")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        overrides = overrides,
        updatedAt = o.optLong("updatedAt", 0L),
    )
}

/** 去掉越界或残缺的课程，防止损坏 / 伪造的数据把界面撑坏。 */
internal fun Schedule.sanitized(): Schedule {
    val valid = courses.mapNotNull { c ->
        val name = c.name.trim().take(80)
        if (name.isEmpty() || c.dayOfWeek !in 1..7 || c.startSlot !in 1..Timetable.MAX_PERIODS) return@mapNotNull null
        val end = c.endSlot.coerceIn(c.startSlot, Timetable.MAX_PERIODS)
        c.copy(name = name, endSlot = end, rowIndex = c.startSlot - 1,
            weeks = c.weeks.filter { it in 1..Timetable.MAX_WEEKS }.distinct().sorted(),
            note = c.note?.take(500), attribute = c.attribute?.trim()?.take(20)?.ifBlank { null })
    }.take(MAX_COURSES)
    val periods = maxOf(slotRows.size, valid.maxOfOrNull { it.endSlot } ?: 0).coerceIn(1, Timetable.MAX_PERIODS)
    return copy(
        courses = valid,
        slotRows = (1..periods).map { SlotRow(it.toString(), it, it) },
        maxWeek = maxWeek.coerceIn(1, Timetable.MAX_WEEKS),
        lastTeachingWeek = lastTeachingWeek.coerceIn(1, Timetable.MAX_WEEKS),
    )
}

private const val MAX_COURSES = 2000

private var idCounter = 0L

/** 新课程 / 新课表的 id：时间戳 + 进程内计数，足以在单机上唯一。 */
@Synchronized
fun newId(prefix: String): String {
    idCounter += 1
    return prefix + java.lang.Long.toString(System.currentTimeMillis(), 36) + java.lang.Long.toString(idCounter, 36)
}
