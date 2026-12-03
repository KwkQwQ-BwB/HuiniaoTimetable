package com.irvingwu.huiniaotable.data

import com.irvingwu.huiniaotable.t
import org.json.JSONArray
import org.json.JSONObject

/** 星期名称，索引 0 对应星期一。 */
val WEEKDAY_NAMES: List<String>
    get() = (1..7).map(::weekdayName)

fun weekdayName(dayOfWeek: Int): String = when (dayOfWeek) {
    1 -> t("星期一", "Monday")
    2 -> t("星期二", "Tuesday")
    3 -> t("星期三", "Wednesday")
    4 -> t("星期四", "Thursday")
    5 -> t("星期五", "Friday")
    6 -> t("星期六", "Saturday")
    7 -> t("星期日", "Sunday")
    else -> t("星期$dayOfWeek", "Day $dayOfWeek")
}

fun weekdayShortName(dayOfWeek: Int): String = when (dayOfWeek) {
    1 -> t("一", "Mon")
    2 -> t("二", "Tue")
    3 -> t("三", "Wed")
    4 -> t("四", "Thu")
    5 -> t("五", "Fri")
    6 -> t("六", "Sat")
    7 -> t("日", "Sun")
    else -> "—"
}

fun weekdayCompactLabel(dayOfWeek: Int): String =
    if (dayOfWeek in 1..7) t("周${weekdayShortName(dayOfWeek)}", weekdayShortName(dayOfWeek)) else "—"

/** 周末列的显示策略。默认「自动」：周六周日没课就不占地方。 */
enum class WeekendMode {
    Auto,
    Always,
    Hide,
    ;

    val label: String
        get() = when (this) {
            Auto -> t("自动", "Auto")
            Always -> t("显示", "Show")
            Hide -> t("隐藏", "Hide")
        }
}

/** 教务表格的节次范围，导入后按单节存储。 */
data class SlotRow(val label: String, val startSlot: Int, val endSlot: Int) {
    companion object {
        val DEFAULT = (1..10).map { SlotRow(it.toString(), it, it) }
        internal val legacyRows = (1..10 step 2).map { SlotRow("$it-${it + 1}", it, it + 1) }
    }
}

/**
 * 一门课在某个星期、某个大节里的一次安排。
 * 同一门课在不同周次段可能被教务系统拆成多条，这是正常的。
 */
data class Course(
    val name: String,
    val classLabel: String? = null,
    val teacher: String? = null,
    val room: String? = null,
    val campus: String? = null,
    val dayOfWeek: Int = 1,
    val startSlot: Int = 1,
    val endSlot: Int = 2,
    val weeks: List<Int> = emptyList(),
    /** 该课程落在课表的第几行（对应 [Schedule.slotRows] 的下标）；导入后恒为 startSlot - 1。 */
    val rowIndex: Int = startSlot - 1,
    /** 稳定标识：调课、撤销和备份都靠它定位，编辑课程字段不会让调课记录失效。 */
    val id: String = "",
    /** 用户自定义的课程颜色（ARGB），为空时按课程名自动配色。 */
    val color: Int? = null,
    val note: String? = null,
    /** 手动添加的课程：重新导入时保留。 */
    val manual: Boolean = false,
    /** 教务系统给出的课程属性（必修、选修、任选……）；页面上没有就是 null，绝不默认成必修。 */
    val attribute: String? = null,
) {
    val span: Int get() = (endSlot - startSlot + 1).coerceAtLeast(1)

    val key: String
        get() = listOf(
            name, classLabel.orEmpty(), teacher.orEmpty(), room.orEmpty(),
            dayOfWeek.toString(), "$startSlot-$endSlot", weeks.joinToString(","),
        ).joinToString("|")

    val slotText: String
        get() = if (startSlot >= endSlot) {
            t("第${startSlot}节", "Period $startSlot")
        } else {
            t("第${startSlot}-${endSlot}节", "Periods $startSlot–$endSlot")
        }

    val weekText: String get() = formatWeeks(weeks)

    val dayText: String get() = weekdayName(dayOfWeek)

    /** 周次解析失败（空）时按「每周都有」处理，避免课程从界面上消失。 */
    fun activeIn(week: Int): Boolean = weeks.isEmpty() || weeks.contains(week)

    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("classLabel", classLabel ?: JSONObject.NULL)
        put("teacher", teacher ?: JSONObject.NULL)
        put("room", room ?: JSONObject.NULL)
        put("campus", campus ?: JSONObject.NULL)
        put("day", dayOfWeek)
        put("startSlot", startSlot)
        put("endSlot", endSlot)
        put("rowIndex", rowIndex)
        put("weeks", JSONArray(weeks))
        put("id", id)
        color?.let { put("color", it) }
        note?.let { put("note", it) }
        if (manual) put("manual", true)
        attribute?.let { put("attribute", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = Course(
            name = o.optString("name"),
            classLabel = o.optNullableString("classLabel")?.cleanClassLabel(),
            // 老缓存里可能还带着职称，读出来时再清一次
            teacher = TeacherNames.clean(o.optNullableString("teacher")),
            room = o.optNullableString("room"),
            campus = o.optNullableString("campus"),
            dayOfWeek = o.optInt("day", 1),
            startSlot = o.optInt("startSlot", 1),
            endSlot = o.optInt("endSlot", 2),
            weeks = o.optJSONArray("weeks").toIntList(),
            rowIndex = o.optInt("rowIndex", 0),
            id = o.optString("id"),
            color = if (o.has("color") && !o.isNull("color")) o.optInt("color") else null,
            note = o.optNullableString("note"),
            manual = o.optBoolean("manual", false),
            attribute = o.optNullableString("attribute"),
        )
    }
}

/** 「无课表课程」：教务系统里已选但没有排上课表时间的课程。 */
data class UnscheduledCourse(
    val name: String,
    val classLabel: String? = null,
    val code: String? = null,
    val teacher: String? = null,
    val category: String? = null,
    val attribute: String? = null,
    /** 只有周次、没有排到具体节次的课（如强智备注里的实践课）。 */
    val weeks: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("classLabel", classLabel ?: JSONObject.NULL)
        put("code", code ?: JSONObject.NULL)
        put("teacher", teacher ?: JSONObject.NULL)
        put("category", category ?: JSONObject.NULL)
        put("attribute", attribute ?: JSONObject.NULL)
        weeks?.let { put("weeks", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = UnscheduledCourse(
            name = o.optString("name"),
            classLabel = o.optNullableString("classLabel")?.cleanClassLabel(),
            code = o.optNullableString("code"),
            teacher = TeacherNames.clean(o.optNullableString("teacher")),
            category = o.optNullableString("category"),
            attribute = o.optNullableString("attribute"),
            weeks = o.optNullableString("weeks"),
        )
    }
}

/** 一次抓取得到的完整课表。 */
data class Schedule(
    val term: String = "",
    val termLabel: String = "",
    val courses: List<Course> = emptyList(),
    val unscheduled: List<UnscheduledCourse> = emptyList(),
    val slotRows: List<SlotRow> = SlotRow.DEFAULT,
    val maxWeek: Int = 20,
    /** 有课程安排的最大周次，用于生成周次选择器（避免出现一堆空白周）。 */
    val lastTeachingWeek: Int = 20,
    val fetchedAt: Long = 0L,
) {
    fun coursesAt(day: Int, rowIndex: Int, week: Int): List<Course> =
        courses.filter { it.dayOfWeek == day && it.rowIndex == rowIndex && it.activeIn(week) }

    fun coursesOnDay(day: Int, week: Int): List<Course> =
        courses.filter { it.dayOfWeek == day && it.activeIn(week) }
            .sortedBy { it.startSlot }

    /** 去重后的课程列表，用于「课程」页。 */
    val distinctCourses: List<Course>
        get() = courses.distinctBy {
            listOf(it.name, it.classLabel, it.teacher, it.room, it.dayOfWeek, it.startSlot, it.endSlot, it.weeks.joinToString(",")).joinToString("|")
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("term", term)
        put("termLabel", termLabel)
        put("maxWeek", maxWeek)
        put("lastTeachingWeek", lastTeachingWeek)
        put("fetchedAt", fetchedAt)
        put("courses", JSONArray().apply { courses.forEach { put(it.toJson()) } })
        put("unscheduled", JSONArray().apply { unscheduled.forEach { put(it.toJson()) } })
        put("slotRows", JSONArray().apply {
            slotRows.forEach { row ->
                put(JSONObject().put("label", row.label).put("start", row.startSlot).put("end", row.endSlot))
            }
        })
    }

    companion object {
        fun fromJson(o: JSONObject): Schedule {
            val rows = mutableListOf<SlotRow>()
            o.optJSONArray("slotRows")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val r = arr.optJSONObject(i) ?: continue
                    rows += SlotRow(r.optString("label"), r.optInt("start", 1), r.optInt("end", 2))
                }
            }
            return Schedule(
                term = o.optString("term"),
                termLabel = o.optString("termLabel"),
                courses = o.optJSONArray("courses").toObjectList { Course.fromJson(it) },
                unscheduled = o.optJSONArray("unscheduled").toObjectList { UnscheduledCourse.fromJson(it) },
                slotRows = rows.ifEmpty { SlotRow.legacyRows },
                maxWeek = o.optInt("maxWeek", 20),
                lastTeachingWeek = o.optInt("lastTeachingWeek", o.optInt("maxWeek", 20)),
                fetchedAt = o.optLong("fetchedAt", 0L),
            )
        }

        fun parse(json: String?): Schedule? = try {
            json?.takeIf { it.isNotBlank() }?.let { fromJson(JSONObject(it)) }
        } catch (t: Throwable) {
            null
        }
    }
}

/** 去掉班级标识两边的括号（如 `(计算机1班)` -> `计算机1班`、`（足球）` -> `足球`）。 */
fun String.cleanClassLabel(): String =
    this.trim()
        .removePrefix("(")
        .removePrefix("（")
        .removeSuffix(")")
        .removeSuffix("）")
        .trim()

/** 把周次压缩成人类可读的文本：2..18 -> "2-18周"。 */
fun formatWeeks(weeks: List<Int>): String {
    if (weeks.isEmpty()) return t("周次未知", "Weeks unknown")
    val sorted = weeks.distinct().sorted()
    val parts = mutableListOf<String>()
    var i = 0
    while (i < sorted.size) {
        var j = i
        while (j + 1 < sorted.size && sorted[j + 1] == sorted[j] + 1) j++
        parts += if (j > i) "${sorted[i]}-${sorted[j]}" else "${sorted[i]}"
        i = j + 1
    }
    val joined = parts.joinToString(t(",", ", "))
    return t("${joined}周", "Weeks $joined")
}

internal fun JSONObject.optNullableString(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() && it != "null" }

internal fun JSONArray?.toIntList(): List<Int> {
    if (this == null) return emptyList()
    val out = mutableListOf<Int>()
    for (i in 0 until length()) out += optInt(i)
    return out
}

internal fun <T> JSONArray?.toObjectList(map: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = mutableListOf<T>()
    for (i in 0 until length()) optJSONObject(i)?.let { out += map(it) }
    return out
}
