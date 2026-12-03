package com.irvingwu.huiniaotable.data

import com.irvingwu.huiniaotable.t
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class ParseException(message: String) : Exception(message)

/** 教务系统页面族。解析策略不同，但最终都产出同一套 [Course]。 */
enum class SchoolFamily {
    Qiangzhi,
    Zhengfang,
    Kingosoft,
    Generic,
}

/**
 * 解析高校教务系统「学期理论课表」页面。
 *
 * 不需要用户选择学校：按页面特征识别强智 / 正方 / 青果，
 * 其余结构用通用表格 + 文本行启发式解析。
 *
 * 强智页面结构：
 * ```
 * <table id="timetable">
 *   <tr><th></th><th>星期一</th>…<th>星期日</th></tr>
 *   <tr>
 *     <th>第1-2节</th>
 *     <td>
 *       <div id="HASH-1-1" class="kbcontent1">课程名<br/>(教学班)<br/>
 *            <font title='周次(节次)'>2-18(周)</font><br/><font title='教室'>第一教学楼501</font></div>
 *       <div id="HASH-1-2" class="kbcontent" style="display:none">课程名<br/><font title='老师'>张三</font><br/>
 *            <font title='周次(节次)'>2-18(周)[01-02节]</font><br/>…<br/>---------------------<br>第二门课…</div>
 *     </td>…
 *   </tr>
 * </table>
 * ```
 *
 * 正方 / 青果的格子则多为「课程名 / 周次 / 教师 / 地点」这类纯文本行，
 * 用 [parseGenericBlock] 统一提取。
 */
object KbParser {

    data class Term(val value: String, val label: String, val selected: Boolean)

    /** [filteredWeek]：页面只显示了某一周（强智「周次」下拉框选了具体周），这时页面上缺少其它周的课程。 */
    data class Parsed(val schedule: Schedule, val terms: List<Term>, val filteredWeek: Int? = null)

    private val BR = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val ROW_BIG = Regex("第?\\s*([一二三四五六七八九十]+)\\s*大节")
    private val DAY = Regex("(?:星期|周)([一二三四五六日天])")
    private val WEEK_LINE = Regex("\\d")
    private val TEACHER_LINE = Regex("^[\\u4e00-\\u9fa5]{2,4}([、,，/]\\s*[\\u4e00-\\u9fa5]{2,4})*$")
    private val ROOM_HINT = Regex("楼|室|馆|场|机房|实验|中心|校区|号|#|\\d")
    private val CLASS_LABEL = Regex("^[(（].*[)）]$")

    /** 只做特征识别，供网页导入界面显示当前识别到的教务系统。 */
    fun detectFamily(html: String): SchoolFamily = detectFamily(Jsoup.parse(html))

    private fun detectFamily(doc: Document): SchoolFamily {
        val raw = doc.outerHtml()
        return when {
            doc.selectFirst("div.kbcontent, div.kbcontent1") != null -> SchoolFamily.Qiangzhi
            doc.selectFirst("table#timetable") != null && raw.contains("kbcontent") -> SchoolFamily.Qiangzhi
            doc.selectFirst("table#kbtable") != null -> SchoolFamily.Zhengfang
            raw.contains("jwglxt") || raw.contains("SafeCodeImg") -> SchoolFamily.Zhengfang
            doc.selectFirst("table#Table1") != null -> SchoolFamily.Kingosoft
            raw.contains("kingosoft") || raw.contains("/xsd/") -> SchoolFamily.Kingosoft
            else -> SchoolFamily.Generic
        }
    }

    fun parse(html: String, fallbackTerm: String = ""): Parsed {
        val doc = Jsoup.parse(html)
        val family = detectFamily(doc)
        val terms = parseTerms(doc)
        val selectedTerm = terms.firstOrNull { it.selected } ?: terms.firstOrNull()

        val tables = doc.select("table").sortedByDescending { it.id().lowercase() in setOf("kbtable", "table1", "timetable") }
        val (slotRows, courses) = tables.firstNotNullOfOrNull { element ->
            val table = AcademicTable(element)
            parseList(table) ?: parseGrid(table, family) ?: parseAcross(table, family)
        }
            ?: throw ParseException(t("没有识别到课程，请打开学期课表，或导入带星期和节次的 HTML / XLSX 表格。", "No classes found. Open the semester timetable or import an HTML / XLSX table with weekdays and periods."))

        val unscheduled = parseUnscheduled(doc) + parseRemarkCourses(doc)
        val merged = coalesce(withAttributes(courses, attributesByName(doc)))
        val (maxWeek, lastTeachingWeek) = weekRange(doc, merged)
        val schedule = Schedule(
            term = selectedTerm?.value ?: fallbackTerm,
            termLabel = selectedTerm?.label ?: fallbackTerm,
            courses = merged,
            unscheduled = unscheduled,
            slotRows = slotRows,
            maxWeek = maxWeek,
            lastTeachingWeek = lastTeachingWeek,
            fetchedAt = System.currentTimeMillis(),
        )
        return Parsed(schedule.byPeriod(), terms, filteredWeek(doc))
    }

    /** 强智「周次」下拉框选中了具体某周时返回该周；选「(全部)」或没有下拉框时为 null。 */
    private fun filteredWeek(doc: Document): Int? =
        doc.selectFirst("select#zc, select[name=zc]")?.select("option")
            ?.firstOrNull { it.hasAttr("selected") }?.attr("value")?.trim()?.toIntOrNull()

    private fun parseGrid(table: AcademicTable, family: SchoolFamily): Pair<List<SlotRow>, List<Course>>? {
        val header = table.rows.indexOfFirst { row -> row.values.any { dayOf(it.text()) != 0 } }
        if (header < 0) return null
        val days = table.rows[header].mapValues { dayOf(it.value.text()) }.filterValues { it != 0 }
        val firstDay = days.keys.min()
        var next = 1
        val periods = table.rows.drop(header + 1).mapNotNull { cells ->
            val (label, slots) = cells.filterKeys { it < firstDay }.values.firstNotNullOfOrNull { cell ->
                parseRowSlots(cell.text(), next)?.let { cell.text().trim() to it }
            }
                ?: return@mapNotNull null
            next = slots.second + 1
            SlotRow(label, slots.first, slots.second) to cells
        }
        val courses = buildList {
            periods.forEachIndexed { index, (row, cells) ->
                for ((column, day) in days) {
                    val cell = cells[column] ?: continue
                    if (periods.getOrNull(index - 1)?.second?.get(column) === cell) continue
                    if (cell.selectFirst("table") != null || cell.attr("colspan").let { (it.toIntOrNull() ?: 1) > 1 }) continue
                    var last = index
                    while (periods.getOrNull(last + 1)?.second?.get(column) === cell) last++
                    addAll(coursesInCell(cell, day, index, row.startSlot, periods[last].first.endSlot, family))
                }
            }
        }
        return if (courses.isEmpty()) null else periods.map { it.first } to courses
    }

    private fun parseAcross(table: AcademicTable, family: SchoolFamily): Pair<List<SlotRow>, List<Course>>? {
        val header = table.rows.indexOfFirst { row -> row.values.count { parseRowSlots(it.text()) != null } >= 2 }
        if (header < 0) return null
        val columns = table.rows[header].mapNotNull { (column, cell) -> parseRowSlots(cell.text())?.let { column to it } }.toMap()
        val courses = buildList {
            for (row in table.rows.drop(header + 1)) {
                val day = row.filterKeys { it < columns.keys.min() }.values.map { dayOf(it.text()) }.firstOrNull { it != 0 } ?: continue
                for ((column, slots) in columns) {
                    val cell = row[column] ?: continue
                    if (row[column - 1] === cell || cell.selectFirst("table") != null) continue
                    val last = columns.keys.last { row[it] === cell }
                    addAll(coursesInCell(cell, day, slots.first - 1, slots.first, columns.getValue(last).second, family))
                }
            }
        }
        if (courses.isEmpty()) return null
        return (1..columns.values.maxOf { it.second }).map { SlotRow(it.toString(), it, it) } to courses
    }

    private fun parseList(table: AcademicTable): Pair<List<SlotRow>, List<Course>>? {
        val header = table.rows.indexOfFirst { row -> row.values.any { it.text() in setOf("课程名称", "课程名") } }
        if (header < 0) return null
        val columns = table.rows[header].map { it.value.text().trim() to it.key }.toMap()
        fun column(vararg labels: String) = labels.firstNotNullOfOrNull { columns[it] }
        val name = column("课程名称", "课程名") ?: return null
        val weekday = column("星期", "星期几", "上课星期") ?: return null
        val period = column("节次", "上课节次", "起始节次", "开始节次") ?: return null
        val lastPeriod = column("结束节次", "终止节次")
        val weeks = column("周次", "上课周次", "教学周")
        val teacher = column("授课教师", "任课教师", "教师", "上课教师")
        val room = column("上课地点", "教室", "上课教室", "地点")
        val attribute = column("课程属性")
        val courses = table.rows.drop(header + 1).flatMap { row ->
            fun text(index: Int?) = index?.let { row[it]?.text()?.trim()?.ifBlank { null } }
            val title = text(name) ?: return@flatMap emptyList()
            val day = text(weekday)?.let { it.toIntOrNull() ?: dayOf(it) } ?: return@flatMap emptyList()
            val rawPeriod = text(period) ?: return@flatMap emptyList()
            if (day !in 1..7) return@flatMap emptyList()
            val periods = text(lastPeriod)?.let { "$rawPeriod-$it" } ?: rawPeriod
            periods.split(',', '，', '、').mapNotNull { part ->
                val slots = parseRowSlots(part) ?: return@mapNotNull null
                Course(title, teacher = TeacherNames.clean(text(teacher)), room = text(room), dayOfWeek = day,
                    startSlot = slots.first, endSlot = slots.second, weeks = parseWeeks(text(weeks).orEmpty()), rowIndex = slots.first - 1,
                    attribute = text(attribute))
            }
        }
        val last = courses.maxOfOrNull { it.endSlot } ?: return null
        return (1..last).map { SlotRow(it.toString(), it, it) } to courses
    }

    private fun dayOf(text: String): Int = when (DAY.find(text.replace(" ", ""))?.groupValues?.get(1) ?: text.trim()) {
        "一" -> 1; "二" -> 2; "三" -> 3; "四" -> 4; "五" -> 5; "六" -> 6; "日", "天" -> 7; else -> 0
    }

    private val periodLabel = Regex("第?(\\d{1,6})(?:[-~至,、](\\d{1,2}))?小?节?")
    private val chinesePeriod = Regex("第?([一二三四五六七八九十]+)节")
    private val explicitPeriods = Regex("[(（]([^()（）]*节)[)）]")
    private val clockRange = Regex("\\d{1,2}:\\d{2}\\s*[-~–—至]\\s*\\d{1,2}:\\d{2}")

    /** 全角数字和标点换成半角，「1－2」「０１，０２」这类写法才认得出。 */
    private fun normalize(text: String): String = buildString {
        for (c in text) append(when (c) {
            in '０'..'９' -> '0' + (c - '０')
            '－', '–', '—', '～', '~' -> '-'
            '，', '、' -> ','
            else -> c
        })
    }

    /**
     * 行标题的节次：「第1-2节」「1－2」「第一大节 (01,02小节) 08:00-09:40」「第345节 09:55-12:20」。
     * [expected] 是按行顺序推出的下一节，用来分辨「第12节」是第 1、2 节连写还是第 12 节。
     */
    private fun parseRowSlots(text: String, expected: Int? = null): Pair<Int, Int>? {
        val clean = normalize(text).replace(clockRange, " ").filterNot { it.isWhitespace() }
        explicitPeriods.find(clean)?.let { match -> parseSlots(match.groupValues[1], expected)?.let { return it } }
        val rest = clean.replace(explicitPeriods, "")
        ROW_BIG.matchEntire(rest)?.let {
            val number = chineseNumber(it.groupValues[1]) ?: return null
            return (number * 2 - 1) to number * 2
        }
        chinesePeriod.matchEntire(rest)?.let {
            val number = chineseNumber(it.groupValues[1]) ?: return null
            return number to number
        }
        val match = periodLabel.matchEntire(rest) ?: return null
        val numbers = match.groupValues[2].toIntOrNull()?.let { end -> listOfNotNull(match.groupValues[1].toIntOrNull(), end) }
            ?: unpack(match.groupValues[1], expected)
            ?: return null
        return range(numbers)
    }

    private fun chineseNumber(raw: String): Int? = when (raw) {
        "一" -> 1; "二" -> 2; "三" -> 3; "四" -> 4; "五" -> 5
        "六" -> 6; "七" -> 7; "八" -> 8; "九" -> 9; "十" -> 10
        else -> null
    }

    private fun coursesInCell(
        cell: Element,
        day: Int,
        rowIndex: Int,
        rowStart: Int,
        rowEnd: Int,
        family: SchoolFamily,
    ): List<Course> {
        if (family == SchoolFamily.Qiangzhi) {
            val parsed = qiangzhiCoursesInCell(cell, day, rowIndex, rowStart, rowEnd)
            if (parsed.isNotEmpty()) return parsed
        }
        val structured = cell.select(".timetable_con").mapNotNull { block ->
            val name = block.selectFirst(".title")?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            fun field(title: String) = block.selectFirst("[title*=$title]")?.parent()?.selectFirst(".timetable-content")?.text()
            val time = field("节/周") ?: field("周次").orEmpty()
            val slots = parseSlots(time) ?: (rowStart to rowEnd)
            Course(name, teacher = TeacherNames.clean(field("教师")), room = field("地点") ?: field("教室"),
                dayOfWeek = day, startSlot = slots.first, endSlot = slots.second, weeks = parseWeeks(time), rowIndex = rowIndex)
        }
        if (structured.isNotEmpty()) return structured
        return cellBlocks(cell).mapNotNull { block ->
            parseGenericBlock(block, day, rowIndex, rowStart, rowEnd)
        }
    }

    /**
     * 强智格子：每门课有一个可见的摘要块 `div.kbcontent1` 和一个隐藏的详情块 `div.kbcontent`，
     * 同一格里的多门课在同一个块里用一行 `-----` 隔开。详情块信息最全（教师、精确节次），优先用它；
     * 摘要块按相同顺序配对，只用来补「单/双周」这类只写在摘要上的周次标记。
     */
    private fun qiangzhiCoursesInCell(
        cell: Element,
        day: Int,
        rowIndex: Int,
        rowStart: Int,
        rowEnd: Int,
    ): List<Course> {
        val details = cell.select("div.kbcontent").filter { it.hasText() }.flatMap(::qzFragments)
        val summaries = cell.select("div.kbcontent1").filter { it.hasText() }.flatMap(::qzFragments)
        val primary = details.ifEmpty { summaries }
        return primary.mapIndexedNotNull { index, fragment ->
            val (name, label) = qzNameAndClass(fragment) ?: return@mapIndexedNotNull null
            val summary = summaries.getOrNull(index)?.takeIf { details.isNotEmpty() && qzNameAndClass(it)?.first == name }
            val time = qzTimeLines(fragment)
            val weeks = summary?.let { qzWeeks(qzTimeLines(it)) }.orEmpty().ifEmpty { qzWeeks(time) }
            val slots = parseSlots(time.joinToString(" ")) ?: (rowStart to rowEnd)
            fun font(match: (String) -> Boolean) = fragment.select("font[title]")
                .firstOrNull { match(it.attr("title").trim()) }?.text()?.replace('\u00a0', ' ')?.trim()?.takeIf { it.isNotBlank() }
            Course(
                name = name,
                classLabel = label ?: font { it in CLASS_TITLES }?.cleanClassLabel()
                    ?: time.firstOrNull { !it.contains("周") && it.endsWith("班") }?.cleanClassLabel(),
                teacher = TeacherNames.clean(font { it in TEACHER_TITLES }),
                room = font { it == "教室" || it == "上课地点" || it == "地点" },
                campus = font { it.contains("教学楼") }?.trim('[', ']', '【', '】')?.takeIf { it.isNotBlank() },
                dayOfWeek = day,
                startSlot = slots.first,
                endSlot = slots.second,
                weeks = weeks,
                rowIndex = rowIndex,
                attribute = font { it.contains("课程属性") },
            )
        }
    }

    private val QZ_SEPARATOR = Regex("-{5,}\\s*(?:<br\\s*/?>)?")
    private val TEACHER_TITLES = setOf("老师", "教师", "任课教师", "授课教师", "上课教师", "任课老师")
    private val CLASS_TITLES = setOf("课堂名称", "教学班", "教学班名称", "上课班级")
    /** 这些 `<font>/<p>` 是课程的附加信息，不是课程名。 */
    private val QZ_META = listOf(
        "周次", "节次", "老师", "教师", "教室", "地点", "教学楼", "通知单", "上课人数", "考核", "显示方式",
        "课程编号", "课序号", "课程属性", "课程性质", "课堂名称", "教学班", "上课班级", "学时", "学分", "备注",
    )

    private fun qzFragments(div: Element): List<Element> =
        div.html().split(QZ_SEPARATOR)
            .map { Jsoup.parseBodyFragment(it).body() }
            .filter { it.text().replace('\u00a0', ' ').isNotBlank() }

    private fun Element.isHidden() = attr("style").replace(" ", "").contains("display:none", ignoreCase = true)

    /** 去掉隐藏节点后按 `<br>` 分行的可见文本。 */
    private fun visibleLines(element: Element): List<String> {
        val clone = element.clone()
        clone.select("*").filter { it !== clone && it.isHidden() }.forEach { it.remove() }
        return clone.html().split(BR)
            .map { Jsoup.parse(it).text().replace('\u00a0', ' ').trim() }
            .filter { it.isNotEmpty() }
    }

    /** 周次 / 节次文本行（有的学校把两者分在 `周次`、`节次` 两个 font 里）。 */
    private fun qzTimeLines(fragment: Element): List<String> =
        fragment.select("font[title]").filter { it.attr("title").let { t -> t.contains("周次") || t.contains("节次") } }
            .flatMap(::visibleLines)

    /** 只看含「周」的行：同一个 font 里的「22软工[5-6]班」这类班级名不能当成周次。 */
    private fun qzWeeks(lines: List<String>): List<Int> {
        val (weekLines, others) = lines.partition { it.contains("周") }
        // 没写「周」字的学校（如「1-16[01-02节]」）退回到除班级名以外的各行
        return weekLines.ifEmpty { others.filterNot { it.endsWith("班") } }.flatMap(::parseWeeks).distinct().sorted()
    }

    /** 第一行课程名；第二行若是括号包着的短文本，则是教学班。 */
    private fun qzNameAndClass(fragment: Element): Pair<String, String?>? {
        val clone = fragment.clone()
        clone.select("font, p").filter { el ->
            el.isHidden() || el.hasAttr("name") || el.attr("title").let { t -> QZ_META.any { t.contains(it) } }
        }.forEach { it.remove() }
        val lines = visibleLines(clone).map { it.trim('●', '◇', ' ') }.filter { it.isNotEmpty() && !it.all { c -> c == '-' } }
        val name = lines.firstOrNull() ?: return null
        val rawClass = lines.drop(1).firstOrNull { it.startsWith("(") || it.startsWith("（") }
            ?: lines.getOrNull(1)?.takeIf { it.length <= 24 }
        return name to rawClass?.cleanClassLabel()?.takeIf { it.isNotBlank() }
    }

    /** 页面里「课程名称 + 课程属性」的列表（如强智已选课程表），用于给课表格子里的课补上课程属性。 */
    private fun attributesByName(doc: Document): Map<String, String> {
        val pairs = doc.select("table").flatMap { element ->
            val rows = AcademicTable(element).rows
            val header = rows.indexOfFirst { row -> row.values.any { it.text().trim() == "课程属性" } }
            if (header < 0) return@flatMap emptyList()
            val columns = rows[header].entries.associate { it.value.text().trim() to it.key }
            val name = columns["课程名称"] ?: columns["课程名"] ?: return@flatMap emptyList()
            val attribute = columns.getValue("课程属性")
            rows.drop(header + 1).mapNotNull { row ->
                val title = row[name]?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val value = row[attribute]?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                title to value
            }
        }
        // 同名课程属性不一致时无法判断，宁可留空也不猜
        return pairs.groupBy({ it.first }, { it.second }).mapNotNull { (k, v) -> v.distinct().singleOrNull()?.let { k to it } }.toMap()
    }

    private fun withAttributes(courses: List<Course>, attributes: Map<String, String>): List<Course> =
        if (attributes.isEmpty()) courses
        else courses.map { if (it.attribute == null) it.copy(attribute = attributes[it.name]) else it }

    /** 把格子拆成若干门课的文本块：优先按 `<hr>`，其次按连续两个 `<br>`。 */
    private fun cellBlocks(cell: Element): List<Element> {
        val html = cell.html().replace("◇", "<br>")
        val parts = html.split(Regex("(?i)<hr[^>]*>"))
        val split = if (parts.size > 1) parts else html.split(Regex("(?i)(?:<br\\s*/?>\\s*){2,}"))
        return split
            .map { Jsoup.parseBodyFragment(it).body() }
            .filter { it.text().isNotBlank() }
    }

    /** 通用文本块解析：课程名 / 周次 / 教师 / 地点，顺序按行启发式判断。 */
    private fun parseGenericBlock(
        block: Element,
        day: Int,
        rowIndex: Int,
        rowStart: Int,
        rowEnd: Int,
    ): Course? {
        val lines = block.html().replace(Regex("(?i)</(?:div|p|li)>"), "<br>").split(BR)
            .map { Jsoup.parse(it).text().replace("\u00a0", " ").trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val joined = lines.joinToString(" ")
        val weeks = weeksFromLines(lines)
        val slots = parseSlots(joined) ?: (rowStart to rowEnd)

        val rest = lines.filterNot { isMetaLine(it) }
        if (rest.isEmpty()) return null

        val name = cleanCourseName(rest.first())
        if (name.isBlank()) return null

        var classLabel: String? = null
        var teacher: String? = null
        var room: String? = null
        var campus: String? = null
        for (line in rest.drop(1)) {
            val label = line.substringBefore('：').substringBefore(':')
            val value = line.removePrefix(label).trimStart('：', ':', ' ')
            when {
                value.isNotEmpty() && label in setOf("教师", "任课教师", "授课教师") -> teacher = TeacherNames.clean(value)
                value.isNotEmpty() && label in setOf("地点", "上课地点", "教室") -> room = value
                classLabel == null && CLASS_LABEL.matches(line) -> classLabel = line.cleanClassLabel()
                teacher == null && TEACHER_LINE.matches(line) -> teacher = TeacherNames.clean(line)
                room == null && ROOM_HINT.containsMatchIn(line) -> room = line.trim('[', ']', '【', '】')
                room == null -> room = line
                campus == null -> campus = line.trim('[', ']', '【', '】')
            }
        }

        return Course(
            name = name,
            classLabel = classLabel,
            teacher = teacher,
            room = room,
            campus = campus,
            dayOfWeek = day,
            startSlot = slots.first,
            endSlot = slots.second,
            weeks = weeks,
            rowIndex = rowIndex,
        )
    }

    private fun isWeekLine(line: String): Boolean {
        val compact = line.replace(" ", "")
        if (!compact.contains("周")) return false
        return WEEK_LINE.containsMatchIn(compact) || compact.contains("单") || compact.contains("双")
    }

    private fun weeksFromLines(lines: List<String>): List<Int> =
        lines.filter { isWeekLine(it) }
            .flatMap { parseWeeks(it) }
            .distinct()
            .sorted()

    private fun isMetaLine(line: String): Boolean {
        val compact = line.replace(" ", "")
        if (isWeekLine(line)) return true
        if (Regex("^第?\\d+[-–~]\\d+节$").matches(compact)) return true
        if (Regex("^\\[?\\d+节\\]?$").matches(compact)) return true
        if (Regex("^\\[?\\d+[-–]\\d+节\\]?$").matches(compact)) return true
        return false
    }

    private fun cleanCourseName(raw: String): String {
        var name = raw.trim()
        name = name.replace(Regex("[（(]\\s*\\d+(?:[-–~,]\\d+)*\\s*周?[^)）]*[)）]"), "").trim()
        name = name.replace(Regex("\\s+"), " ")
        return name
    }

    /**
     * 同一门课如果被教务系统拆在相邻大节（1-2 节 + 3 节），合并成一条，
     * 这样三节课的课在界面上是一个连续方块。
     */
    private fun coalesce(courses: List<Course>): List<Course> {
        val grouped = courses.groupBy {
            listOf(
                it.name, it.classLabel.orEmpty(), it.teacher.orEmpty(), it.room.orEmpty(),
                it.campus.orEmpty(), it.attribute.orEmpty(), it.dayOfWeek.toString(), it.weeks.sorted().joinToString(","),
            ).joinToString("|")
        }
        val out = mutableListOf<Course>()
        for (list in grouped.values) {
            var current: Course? = null
            for (course in list.sortedBy { it.startSlot }) {
                val cur = current
                if (cur != null && course.startSlot <= cur.endSlot + 1) {
                    current = cur.copy(endSlot = maxOf(cur.endSlot, course.endSlot))
                } else {
                    cur?.let { out += it }
                    current = course
                }
            }
            current?.let { out += it }
        }
        return out.sortedWith(compareBy({ it.dayOfWeek }, { it.startSlot }))
    }

    /**
     * 解析周次文本，支持 "2-18(周)"、"2,4,6,8(周)"、"1-16(周)[01-02节]"、含「单/双」的写法。
     * 周次是课程的固有属性，与查看第几周无关。
     */
    fun parseWeeks(raw: String): List<Int> {
        if (raw.isBlank()) return emptyList()
        val text = raw.replace(Regex("[（(\\[【]?第?\\s*\\d+(?:\\s*[-–~,，]\\s*\\d+)*\\s*节[）)\\]】]?"), " ")
            .replace(Regex("(?:星期|周)[一二三四五六日天]"), " ")
        val groups = Regex("(\\d{1,2}(?:\\s*[-–~～至]\\s*\\d{1,2})?(?:\\s*[,，、]\\s*\\d{1,2}(?:\\s*[-–~～至]\\s*\\d{1,2})?)*)\\s*(?:[(（]?周[)）]?)?\\s*[(（]?([单双])?")
        return buildSet {
            for (group in groups.findAll(text)) {
                for (part in group.groupValues[1].split(',', '，', '、')) {
                    val bounds = part.split(Regex("[-–~～至]")).map { it.trim().toInt() }
                    for (week in minOf(bounds.first(), bounds.last())..maxOf(bounds.first(), bounds.last())) {
                        if (week in 1..40 && when (group.groupValues[2]) {
                            "单" -> week % 2 == 1
                            "双" -> week % 2 == 0
                            else -> true
                        }) add(week)
                    }
                }
            }
        }.sorted()
    }

    /** 「1-2节」「01-02节」「[0102节]」「[030405节]」「14-14小节」「第345节」：强智有时把节次连写。 */
    private val inlinePeriod = Regex("(\\d{1,2}(?:\\s*[-~,]\\s*\\d{1,2})+|\\d{3,}|\\d{1,2})\\s*小?节")

    internal fun parseSlots(raw: String, expected: Int? = null): Pair<Int, Int>? {
        val token = inlinePeriod.find(normalize(raw))?.groupValues?.get(1) ?: return null
        val numbers = if (token.all { it.isDigit() }) unpack(token, expected) ?: return null
        else Regex("\\d{1,2}").findAll(token).map { it.value.toInt() }.toList()
        return range(numbers)
    }

    /**
     * 连写的节次：偶数位且两位一组连续（0102、030405、1011）按两位拆；否则每位一节且连续（12、345）按一位拆。
     * 两位数只有在「从 [expected] 开始连续」时才当成连写，不然「12」就是第 12 节。
     */
    private fun unpack(token: String, expected: Int?): List<Int>? {
        fun List<Int>.consecutive() = zipWithNext().all { (a, b) -> b == a + 1 }
        val digits = token.map { it.digitToInt() }
        return when {
            token.length > 2 -> token.takeIf { it.length % 2 == 0 }?.chunked(2)?.map { it.toInt() }?.takeIf { it.consecutive() }
                ?: digits.takeIf { it.consecutive() }
            token.length == 2 && expected != null && digits.consecutive() && digits.first() == expected -> digits
            else -> listOf(token.toInt())
        }
    }

    private fun range(numbers: List<Int>): Pair<Int, Int>? {
        if (numbers.isEmpty()) return null
        val start = numbers.min()
        val end = numbers.max()
        return (start to end).takeIf { start in 1..30 && end in start..30 }
    }

    /**
     * 返回 (maxWeek, lastTeachingWeek)。
     *
     * 周次下拉框里通常列满 30 周（教务系统的通用上限），用它当上界是为了让「当前周」
     * 不会被错误地截断；而界面上生成周次选择器时用有课的周次，避免出现一堆空白周。
     */
    private fun weekRange(doc: Document, courses: List<Course>): Pair<Int, Int> {
        val fromSelect = doc.select("select#zc option, select[name=zc] option")
            .mapNotNull { it.attr("value").toIntOrNull() }
            .maxOrNull()
        val fromCourses = courses.flatMap { it.weeks }.maxOrNull()
        val lastTeaching = (fromCourses ?: fromSelect ?: 20).coerceIn(1, 40)
        val max = maxOf(lastTeaching, fromSelect ?: lastTeaching).coerceIn(lastTeaching, 40)
        return max to lastTeaching
    }

    private fun parseTerms(doc: Document): List<Term> =
        doc.select("select#xnxq01id option, select[name=xnxq01id] option, select#xq option, select[name=xq] option")
            .mapNotNull { option ->
                val value = option.attr("value").trim()
                if (value.isEmpty()) null
                else Term(value, option.text().trim().ifBlank { value }, option.hasAttr("selected"))
            }

    /** 「无课表课程」表：按表头取列，不同学校列的顺序和多少都不一样。 */
    private fun parseUnscheduled(doc: Document): List<UnscheduledCourse> {
        val table = doc.selectFirst("table#dataTables") ?: return emptyList()
        val rows = AcademicTable(table).rows
        val header = rows.indexOfFirst { row -> row.values.any { it.text().trim() in setOf("课程名称", "课程名") } }
        if (header < 0) return emptyList()
        val columns = rows[header].entries.associate { it.value.text().trim() to it.key }
        fun column(vararg labels: String) = labels.firstNotNullOfOrNull { columns[it] }
        val name = column("课程名称", "课程名") ?: return emptyList()
        val classLabel = column("上课班级", "教学班", "课堂名称")
        val code = column("课程编号", "课程号")
        val teacher = column("授课教师", "任课教师", "教师", "老师")
        val category = column("课程性质", "课程类别")
        val attribute = column("课程属性")
        return rows.drop(header + 1).mapNotNull { row ->
            fun text(index: Int?) = index?.let { row[it]?.text()?.replace('\u00a0', ' ')?.trim()?.takeIf { v -> v.isNotEmpty() } }
            UnscheduledCourse(
                name = text(name) ?: return@mapNotNull null,
                classLabel = text(classLabel)?.cleanClassLabel()?.takeIf { it.isNotBlank() },
                code = text(code),
                teacher = TeacherNames.clean(text(teacher)),
                category = text(category),
                attribute = text(attribute),
            )
        }
    }

    private val REMARK_COURSE = Regex("^(.+?)\\s+(\\S+)\\s+(\\d[\\d,，\\-]*\\s*周.*)$")

    /** 强智课表末行「备注」里的实践课：`课程名 教师 1-8周;课程名 教师 9-16周;`。 */
    private fun parseRemarkCourses(doc: Document): List<UnscheduledCourse> {
        val table = doc.selectFirst("table#timetable") ?: return emptyList()
        val remark = table.select("tr").firstOrNull { it.selectFirst("th, td")?.text()?.trim()?.startsWith("备注") == true }
            ?: return emptyList()
        val text = remark.select("td").joinToString(";") { it.text() }.replace('\u00a0', ' ')
        return text.split(';', '；').mapNotNull { part ->
            val match = REMARK_COURSE.matchEntire(part.trim()) ?: return@mapNotNull null
            UnscheduledCourse(name = match.groupValues[1].trim(), teacher = TeacherNames.clean(match.groupValues[2]), weeks = match.groupValues[3].trim())
        }
    }
}
