package com.irvingwu.huiniaotable

import com.irvingwu.huiniaotable.data.HttpClient
import com.irvingwu.huiniaotable.data.HttpResult
import com.irvingwu.huiniaotable.data.PortalSession
import com.irvingwu.huiniaotable.data.PortalSource
import com.irvingwu.huiniaotable.data.PortalSync
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** 教务同步：会话过期 / 出错 / 只有一周时都不能动本地课表；Cookie 只发给原站点、不出现在日志里。 */
class PortalSyncTest {

    private val fullTerm = checkNotNull(javaClass.classLoader?.getResourceAsStream("qz_full_term.html")).use { it.readBytes().toString(Charsets.UTF_8) }
    private val source = PortalSource("https://jw.example.edu.cn/jsxsd/xskb/xskb_list.do", "POST", mapOf("xnxq01id" to "2026-2027-1", "zc" to "6"))
    private fun result(code: Int, body: String) = HttpResult(code, body, source.url)

    @Test
    fun `整学期课表视为成功`() {
        val outcome = PortalSync.interpret(result(200, fullTerm), "JSESSIONID=fake")
        assertTrue(outcome is PortalSync.Outcome.Success)
        assertEquals(8, (outcome as PortalSync.Outcome.Success).parsed.schedule.courses.size)
    }

    @Test
    fun `跳回登录页或 401 视为会话过期`() {
        val login = """<html><body><form id="loginForm"><input name="userAccount"><input type="password" name="userPassword"></form></body></html>"""
        assertEquals(PortalSync.Outcome.Expired, PortalSync.interpret(result(200, login), ""))
        assertEquals(PortalSync.Outcome.Expired, PortalSync.interpret(result(401, ""), ""))
        assertTrue(PortalSync.interpret(result(500, ""), "") is PortalSync.Outcome.Failed)
        assertTrue("空白页不能清空课表", PortalSync.interpret(result(200, "<html><body>系统维护中</body></html>"), "") is PortalSync.Outcome.Failed)
    }

    @Test
    fun `仍然只返回一周时不算成功`() {
        val oneWeek = fullTerm.replace("<option value=\"6\">第6周</option>", "<option value=\"6\" selected>第6周</option>")
        assertTrue(PortalSync.interpret(result(200, oneWeek), "") is PortalSync.Outcome.Failed)
    }

    @Test
    fun `重放请求时周次改为全部 学期不变`() {
        assertEquals(mapOf("xnxq01id" to "2026-2027-1", "zc" to ""), source.wholeTerm().fields)
        assertEquals(source, PortalSource.fromJson(source.toJson()))
    }

    @Test
    fun `只接受 HTTPS 会话 且 toString 不含 Cookie`() {
        val session = PortalSession(source, "JSESSIONID=secret-value", "t1")
        assertEquals(session, PortalSession.fromJson(session.toJson()))
        assertFalse(session.toString().contains("secret-value"))
        assertNull(PortalSession.fromJson(session.copy(source = source.copy(url = "http://jw.example.edu.cn/")).toJson()))
        val refused = PortalSync.fetch(session.copy(source = source.copy(url = "http://127.0.0.1:1/")))
        assertTrue(refused is PortalSync.Outcome.Failed)
    }

    @Test
    fun `预置的 Cookie 只发给原站点 拒收别的域名塞来的 Cookie 并保留续期结果`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var received: String? = null
        server.createContext("/") { exchange ->
            received = exchange.requestHeaders.getFirst("Cookie")
            exchange.responseHeaders.add("Set-Cookie", "JSESSIONID=renewed; Path=/")
            exchange.responseHeaders.add("Set-Cookie", "evil=1; Domain=attacker.example")
            exchange.sendResponseHeaders(200, 2)
            exchange.responseBody.use { it.write("ok".toByteArray()) }
        }
        server.start()
        try {
            val http = HttpClient()
            http.seedCookies("127.0.0.1", "JSESSIONID=old; route=a")
            http.get("http://127.0.0.1:${server.address.port}/")
            assertEquals("JSESSIONID=old; route=a", received)
            assertEquals("JSESSIONID=renewed; route=a", http.cookiesFor("127.0.0.1"))
            assertEquals("", http.cookiesFor("attacker.example"))
        } finally {
            server.stop(0)
        }
    }
}
