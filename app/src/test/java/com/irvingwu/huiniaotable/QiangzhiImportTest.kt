package com.irvingwu.huiniaotable

import com.irvingwu.huiniaotable.data.KbParser
import com.irvingwu.huiniaotable.data.Timetable
import com.irvingwu.huiniaotable.data.TimetableEdits
import com.irvingwu.huiniaotable.data.withCourseIds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * 强智整学期课表导入的回归测试。样本 qz_full_term.html 复刻了多所学校真实页面的结构变体，数据全部虚构。
 */
class QiangzhiImportTest {

    private val defaultLocale = Locale.getDefault()
    @Before fun chinese() = Locale.setDefault(Locale.CHINA)
    @After fun restore() = Locale.setDefault(defaultLocale)

    private val html = checkNotNull(javaClass.classLoader?.getResourceAsStream("qz_full_term.html")).use { it.readBytes().toString(Charsets.UTF_8) }
    private val parsed by lazy { KbParser.parse(html) }
    private val courses get() = parsed.schedule.courses
    private fun named(name: String) = courses.filter { it.name == name }

    @Test
    fun `整学期页面一门不漏 同格多门课各自成课`() {
        assertEquals(null, parsed.filteredWeek)
        assertEquals(
            listOf("操作系统", "嵌入式系统", "大学化学", "概率论与数理统计", "概率论与数理统计", "计算思维", "算法设计与分析", "大学体育").sorted(),
            courses.map { it.name }.sorted(),
        )
        val os = named("操作系统").single()
        val embedded = named("嵌入式系统").single()
        assertEquals(listOf(1, 1, 2), listOf(os.dayOfWeek, os.startSlot, os.endSlot))
        assertEquals((2..9).toList(), os.weeks)
        assertEquals((10..17).toList(), embedded.weeks)
        assertEquals("A-106", os.room)
        assertEquals("A-403", embedded.room)
    }

    @Test
    fun `教师来自老师或教师字段 去掉职称 多位教师都保留`() {
        assertEquals("孙老师", named("操作系统").single().teacher)
        assertEquals("钱老师、李老师", named("嵌入式系统").single().teacher)
        assertEquals("周老师", named("大学化学").single().teacher)
        assertEquals("屈老师", named("算法设计与分析").single().teacher)
        assertEquals("林老师", named("大学体育").single().teacher)
        assertTrue(courses.all { it.teacher != null })
    }

    @Test
    fun `课程名不会被隐藏的课程编号或考核方式顶替`() {
        val algo = named("算法设计与分析").single()
        assertEquals("22软工[5-6]班", algo.classLabel)
        assertEquals("厚德楼B201", algo.room)
        assertEquals("厚德楼", algo.campus)
    }

    @Test
    fun `周次 单双周 不连续周与同课多种安排`() {
        // 周次 font 里还夹着「22软工[5-6]班」，[5-6] 不能被当成第 5、6 周
        assertEquals((1..15 step 2).toList(), named("算法设计与分析").single().weeks)
        val prob = named("概率论与数理统计").sortedBy { it.weeks.size }
        assertEquals(listOf(8), prob[0].weeks)
        assertEquals((1..5) + 9 + (11..16), prob[1].weeks)
    }

    @Test
    fun `节次 连写节次与分开写的周次节次`() {
        val thinking = named("计算思维").single()
        assertEquals(Triple(4, 3, 5), Triple(thinking.dayOfWeek, thinking.startSlot, thinking.endSlot))
        assertEquals((9..11).toList(), thinking.weeks)
        assertEquals(5 to 6, named("大学体育").single().let { it.startSlot to it.endSlot })
        assertEquals(3, KbParser.parseSlots("[030405节]")!!.first)
        assertEquals(1 to 2, KbParser.parseSlots("1-16(周)[0102节]"))
        assertEquals(14 to 14, KbParser.parseSlots("星期一(14-14小节)"))
    }

    @Test
    fun `课程属性取自页面 没有就留空 绝不默认必修`() {
        assertEquals("必修", named("操作系统").single().attribute)
        assertEquals("限选", named("嵌入式系统").single().attribute)
        assertEquals("任选", named("计算思维").single().attribute)
        assertEquals("选修", named("算法设计与分析").single().attribute)
        assertNull("页面没有给出属性的课程不能被补成必修", named("大学化学").single().attribute)
    }

    @Test
    fun `无课表课程按表头取列 备注行实践课也导入`() {
        val unscheduled = parsed.schedule.unscheduled
        val innovation = unscheduled.single { it.name == "创新创业实践" }
        assertEquals("CX001", innovation.code)
        assertEquals("全校1班", innovation.classLabel)
        assertEquals("何老师", innovation.teacher)
        assertEquals("任选", innovation.attribute)
        assertEquals("通识教育", innovation.category)
        val military = unscheduled.single { it.name == "军事理论" }
        assertEquals("吴老师", military.teacher)
        assertEquals("1-2周", military.weeks)
        assertEquals("郑老师、王老师", unscheduled.single { it.name == "认识实习" }.teacher)
    }

    @Test
    fun `大节行标题的各种写法都能认出`() {
        val labels = listOf("第一大节 (01,02小节) 08:00-09:40", "1－2", "第12节 08:00-09:35", "第345节 09:55-12:20")
        val pageFor = { label: String, second: String ->
            """<table id="kbtable"><tr><th></th><th>星期一</th></tr>
               <tr><th>$label</th><td><div class="kbcontent">甲课<br><font title='老师'>甲老师</font><br><font title='周次(节次)'>1-2(周)</font><br></div></td></tr>
               <tr><th>$second</th><td><div class="kbcontent">乙课<br><font title='老师'>乙老师</font><br><font title='周次(节次)'>1-2(周)</font><br></div></td></tr></table>"""
        }
        assertEquals(listOf(1 to 2, 3 to 4), KbParser.parse(pageFor(labels[0], "第二大节 (03,04小节) 10:00-11:40")).schedule.courses.map { it.startSlot to it.endSlot })
        assertEquals(listOf(1 to 2, 3 to 4), KbParser.parse(pageFor(labels[1], "3－4")).schedule.courses.map { it.startSlot to it.endSlot })
        assertEquals(listOf(1 to 2, 3 to 5), KbParser.parse(pageFor(labels[2], labels[3])).schedule.courses.map { it.startSlot to it.endSlot })
    }

    @Test
    fun `周次没写周字时仍能解析 不会退化成每周都有`() {
        val page = """<table id="kbtable"><tr><th></th><th>星期二</th></tr>
            <tr><th>第1-2节</th><td><div class="kbcontent">丙课<br><font title='老师'>丙老师</font><br><font title='周次(节次)'>3-8[01-02节]</font><br></div></td></tr></table>"""
        assertEquals((3..8).toList(), KbParser.parse(page).schedule.courses.single().weeks)
    }

    @Test
    fun `周次下拉框选了某一周时标记出来`() {
        val oneWeek = html.replace("<option value=\"6\">第6周</option>", "<option value=\"6\" selected>第6周</option>")
        assertEquals(6, KbParser.parse(oneWeek).filteredWeek)
    }

    @Test
    fun `同一份数据重复导入完全不变 调课记录保留`() {
        val base = Timetable("t", "x", parsed.schedule.withCourseIds())
        val once = TimetableEdits.replaceImported(base, KbParser.parse(html).schedule)
        val twice = TimetableEdits.replaceImported(once, KbParser.parse(html).schedule)
        assertEquals(once.courses, twice.courses)
        assertEquals(courses.size, twice.courses.size)
        assertEquals(once.courses.map { it.id }.toSet().size, once.courses.size)
    }
}
