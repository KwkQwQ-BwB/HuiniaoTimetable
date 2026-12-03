package com.irvingwu.huiniaotable

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.irvingwu.huiniaotable.data.EditResult
import com.irvingwu.huiniaotable.data.ImportMode
import com.irvingwu.huiniaotable.data.KbParser
import com.irvingwu.huiniaotable.data.Library
import com.irvingwu.huiniaotable.data.LibraryCodec
import com.irvingwu.huiniaotable.data.OccurrenceKey
import com.irvingwu.huiniaotable.data.Override
import com.irvingwu.huiniaotable.data.PortalSession
import com.irvingwu.huiniaotable.data.PortalSource
import com.irvingwu.huiniaotable.data.PortalSync
import com.irvingwu.huiniaotable.data.Timetable
import com.irvingwu.huiniaotable.data.TimetableRepository
import com.irvingwu.huiniaotable.data.UiPrefs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 网页导入 → 保存登录会话 → 打开 App 时同步 的完整流程（教务请求换成离线的假实现，不连真实系统）。
 */
@RunWith(RobolectricTestRunner::class)
class PortalSyncRepositoryTest {

    private val html = checkNotNull(javaClass.classLoader?.getResourceAsStream("qz_full_term.html")).use { it.readBytes().toString(Charsets.UTF_8) }
    private val session = PortalSession(PortalSource("https://jw.example.edu.cn/jsxsd/xskb/xskb_list.do", "POST", mapOf("zc" to "6")), "JSESSIONID=fake", "")
    private val originalFetcher = TimetableRepository.portalFetcher
    private val calls = AtomicInteger()
    private val state get() = TimetableRepository.state.value

    private val defaultLocale = java.util.Locale.getDefault()

    @Before
    fun seed() {
        java.util.Locale.setDefault(java.util.Locale.CHINA)
        TimetableRepository.init(ApplicationProvider.getApplicationContext<Context>())
        val empty = Timetable("sync", "同步测试", termStart = java.time.LocalDate.now())
        TimetableRepository.restoreBackup(LibraryCodec.encode(Library(listOf(empty), empty.id), UiPrefs().toJson()))
        runBlocking { TimetableRepository.saveImport(KbParser.parse(html), "https://jw.example.edu.cn/", ImportMode.UpdateActive, session) }
    }

    @After
    fun tearDown() {
        java.util.Locale.setDefault(defaultLocale)
        TimetableRepository.portalFetcher = originalFetcher
        TimetableRepository.forgetPortalSession()
    }

    private fun respond(outcome: () -> PortalSync.Outcome) {
        TimetableRepository.portalFetcher = { calls.incrementAndGet(); outcome() }
    }

    private fun syncAndWait(manual: Boolean = true) {
        TimetableRepository.syncNow(manual)
        waitIdle()
    }

    private fun waitIdle() {
        val deadline = System.currentTimeMillis() + 10_000
        while (state.sync.running && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertFalse("同步超时", state.sync.running)
    }

    @Test
    fun `网页导入后保存会话 同步更新课程并保留调课 重复同步无改动`() {
        assertTrue(state.sync.connected)
        assertEquals("jw.example.edu.cn", state.sync.host)
        val os = state.timetable!!.courses.first { it.name == "操作系统" }
        TimetableRepository.edit("停课") { EditResult.Ok(it.copy(overrides = mapOf(OccurrenceKey(os.id, 3) to Override.Cancelled))) }

        respond { PortalSync.Outcome.Success(KbParser.parse(html.replace("A-106", "A-107")), "JSESSIONID=renewed") }
        syncAndWait()
        val synced = state.timetable!!
        assertEquals("A-107", synced.courses.first { it.name == "操作系统" }.room)
        assertEquals("必修", synced.courses.first { it.name == "操作系统" }.attribute)
        assertEquals(Override.Cancelled, synced.overrides[OccurrenceKey(os.id, 3)])
        assertEquals("同步课表", state.history.undoLabel)
        assertNull(state.sync.error)

        val before = state.timetable!!
        val historyBefore = state.history
        syncAndWait()
        assertEquals(before.courses, state.timetable!!.courses)
        assertEquals(before.overrides, state.timetable!!.overrides)
        assertEquals("重复同步不应产生撤销记录", historyBefore, state.history)
        assertEquals("课表已是最新", state.message)
    }

    @Test
    fun `会话过期 清除登录状态并提示 课表不变`() {
        val before = state.timetable!!.courses
        respond { PortalSync.Outcome.Expired }
        syncAndWait(manual = false)
        assertFalse(state.sync.connected)
        assertEquals(before, state.timetable!!.courses)
        assertTrue(state.message!!.contains("过期"))
        assertTrue(state.sync.error!!.contains("过期"))
    }

    @Test
    fun `网络失败 课表不变 自动同步不弹提示`() {
        val before = state.timetable!!
        TimetableRepository.consumeMessage()
        respond { PortalSync.Outcome.Failed("连不上教务系统") }
        syncAndWait(manual = false)
        assertEquals(before, state.timetable!!)
        assertTrue(state.sync.connected)
        assertEquals("连不上教务系统", state.sync.error)
        assertNull(state.message)
    }

    @Test
    fun `教务返回别的学期时不覆盖`() {
        val before = state.timetable!!.courses
        respond { PortalSync.Outcome.Success(KbParser.parse(html.replace("value=\"2026-2027-1\" selected=\"selected\"", "value=\"2026-2027-1\"").replace("<option value=\"2025-2026-2\">", "<option value=\"2025-2026-2\" selected>")), "") }
        syncAndWait()
        assertEquals(before, state.timetable!!.courses)
        assertTrue(state.sync.error!!.contains("不是同一学期"))
    }

    @Test
    fun `同时触发多次只请求一次`() {
        val gate = CountDownLatch(1)
        respond { gate.await(5, TimeUnit.SECONDS); PortalSync.Outcome.Failed("x") }
        repeat(3) { TimetableRepository.syncNow(manual = false) }
        gate.countDown()
        waitIdle()
        assertEquals(1, calls.get())
    }

    @Test
    fun `删除同步绑定的课表后不再保留登录状态`() {
        TimetableRepository.createTimetable("另一张")
        TimetableRepository.deleteTimetable("sync")
        assertFalse(state.sync.connected)
        assertNull(TimetableRepository.savedCookiesFor("https://jw.example.edu.cn/jsxsd/"))
    }
}
