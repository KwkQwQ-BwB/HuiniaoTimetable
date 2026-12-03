package com.irvingwu.huiniaotable.data

import android.util.AtomicFile
import com.irvingwu.huiniaotable.t
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** 本机保存的全部课表与当前使用的那一张。 */
data class Library(val timetables: List<Timetable>, val activeId: String) {
    val active: Timetable? get() = timetables.firstOrNull { it.id == activeId } ?: timetables.firstOrNull()

    fun replace(timetable: Timetable): Library =
        copy(timetables = timetables.map { if (it.id == timetable.id) timetable else it })

    companion object {
        val Empty = Library(emptyList(), "")
    }
}

/** 课表库的 JSON 编解码，同时用作备份文件格式。纯 JVM 代码，便于单元测试。 */
object LibraryCodec {
    const val FORMAT = "huiniao-timetables"
    const val VERSION = 2
    private const val MAX_BACKUP_BYTES = 4 * 1024 * 1024
    private const val MAX_TIMETABLES = 50

    fun encode(library: Library, settings: JSONObject? = null): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("activeId", library.activeId)
        put("timetables", JSONArray().apply { library.timetables.forEach { put(it.toJson()) } })
        settings?.let { put("settings", it) }
    }.toString()

    /** 解析课表库 / 备份。格式不对时抛出带可读信息的 [ParseException]，绝不返回半截数据。 */
    fun decode(text: String): Pair<Library, JSONObject?> {
        if (text.length > MAX_BACKUP_BYTES) throw ParseException(t("备份文件过大", "Backup file is too large"))
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw ParseException(t("不是有效的备份文件", "Not a valid backup file"))
        }
        if (root.optString("format") != FORMAT) throw ParseException(t("不是灰鸟课表的备份文件", "Not a Huiniao backup file"))
        if (root.optInt("version", 0) > VERSION) throw ParseException(t("备份来自更新版本的灰鸟课表，请先升级", "This backup is from a newer version. Update the app first."))
        val array = root.optJSONArray("timetables") ?: throw ParseException(t("备份中没有课表", "The backup contains no timetables"))
        val timetables = (0 until minOf(array.length(), MAX_TIMETABLES)).mapNotNull { array.optJSONObject(it)?.let(::timetableFromJson) }
            .distinctBy { it.id }
        if (timetables.isEmpty()) throw ParseException(t("备份中没有课表", "The backup contains no timetables"))
        val activeId = root.optString("activeId").takeIf { id -> timetables.any { it.id == id } } ?: timetables.first().id
        return Library(timetables, activeId) to root.optJSONObject("settings")
    }

    /**
     * 把 2.0 之前保存在 SharedPreferences 里的单张课表和调课记录迁移成课表库。
     * 旧调课记录的键是「原始周#课程全部字段」，值是打包的位置：
     * `<=0` 停课；`<1000` 同周的「星期*100+行」；否则「目标周*10000+星期*100+行」。
     */
    fun migrateLegacy(scheduleJson: String?, placementsJson: String?, termStart: LocalDate?, defaultName: String): Library? {
        val legacy = Schedule.parse(scheduleJson) ?: return null
        val placements = parsePlacements(placementsJson)
        val normalized = legacy.byPeriod()
        val movedPlacements = if (normalized !== legacy) legacy.placementsByPeriod(placements) else placements
        val schedule = normalized.sanitized().withCourseIds()
        val byKey = schedule.courses.associateBy { it.key }
        val overrides = LinkedHashMap<OccurrenceKey, Override>()
        for ((key, packed) in movedPlacements) {
            val origin = key.substringBefore('#').toIntOrNull()?.takeIf { it in 1..Timetable.MAX_WEEKS } ?: continue
            val course = byKey[key.substringAfter('#')] ?: continue
            val (week, day, row) = when {
                packed <= 0 -> { overrides[OccurrenceKey(course.id, origin)] = Override.Cancelled; continue }
                packed < 1000 -> Triple(origin, packed / 100, packed % 100)
                else -> Triple(packed / 10000, packed % 10000 / 100, packed % 100)
            }
            val start = row + 1
            if (week !in 1..Timetable.MAX_WEEKS || day !in 1..7 || start + course.span - 1 > Timetable.MAX_PERIODS) continue
            if (week == origin && day == course.dayOfWeek && start == course.startSlot) continue
            overrides[OccurrenceKey(course.id, origin)] = Override.Moved(week, day, start, course.span)
        }
        val periods = maxOf(schedule.slotRows.size, overrides.values.maxOfOrNull { (it as? Override.Moved)?.let { m -> m.startSlot + m.span - 1 } ?: 0 } ?: 0)
        val timetable = Timetable(
            id = newId("t"),
            name = schedule.termLabel.ifBlank { defaultName },
            schedule = schedule.copy(slotRows = (1..periods).map { SlotRow(it.toString(), it, it) }),
            termStart = termStart,
            overrides = overrides,
            updatedAt = System.currentTimeMillis(),
        )
        return Library(listOf(timetable), timetable.id)
    }

    private fun parsePlacements(json: String?): Map<String, Int> = try {
        val obj = json?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
        buildMap { obj?.keys()?.forEach { key -> put(key, obj.optInt(key, 0)) } }
    } catch (e: Exception) {
        emptyMap()
    }
}

/** 课表库文件：原子写入（先写临时文件再替换），写到一半断电也不会损坏旧数据。 */
class TimetableStore(dir: File) {
    private val file = AtomicFile(File(dir, "timetables.json"))

    fun exists(): Boolean = file.baseFile.exists()

    fun load(): Library? = try {
        if (!file.baseFile.exists()) null else LibraryCodec.decode(String(file.readFully(), Charsets.UTF_8)).first
    } catch (e: Exception) {
        null
    }

    @Synchronized
    fun save(library: Library) {
        val out = file.startWrite()
        try {
            out.write(LibraryCodec.encode(library).toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}
