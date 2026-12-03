package com.irvingwu.huiniaotable.data

import com.irvingwu.huiniaotable.t
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.net.URI

/**
 * 网页导入时读到课表的那个请求（强智是 `xskb_list.do` 的表单提交）。之后用保存的登录 Cookie 重放它即可拿到课表。
 * [fields] 是页面表单的字段（学期 `xnxq01id`、周次 `zc` 等），不含任何账号或密码。
 */
data class PortalSource(val url: String, val method: String = "GET", val fields: Map<String, String> = emptyMap()) {
    val host: String get() = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()

    /** 只对 HTTPS 页面保存和重放登录状态，Cookie 绝不走明文 HTTP。 */
    val isSecure: Boolean get() = runCatching { URI(url) }.getOrNull()?.let { it.scheme == "https" && !it.host.isNullOrBlank() && it.userInfo == null } == true

    /** 强智「周次」选「(全部)」才是整学期课表；选了某一周时页面只有那一周的课。 */
    fun wholeTerm(): PortalSource = if ("zc" in fields) copy(fields = fields + ("zc" to "")) else this

    fun toJson(): JSONObject = JSONObject().put("url", url).put("method", method)
        .put("fields", JSONObject().apply { fields.forEach { (k, v) -> put(k, v) } })

    companion object {
        fun fromJson(o: JSONObject?): PortalSource? {
            val url = o?.optString("url")?.takeIf { it.isNotBlank() } ?: return null
            val fields = o.optJSONObject("fields")?.let { f -> f.keys().asSequence().associateWith { f.optString(it) } }.orEmpty()
            val method = o.optString("method").uppercase().takeIf { it == "POST" } ?: "GET"
            return PortalSource(url, method, fields)
        }
    }
}

/** 保存的教务登录会话：课表请求 + 该站点的 Cookie + 同步到哪张课表。只以 Keystore 加密后的形式落盘。 */
data class PortalSession(val source: PortalSource, val cookies: String, val timetableId: String) {
    fun toJson(): String = JSONObject().put("source", source.toJson()).put("cookies", cookies).put("timetable", timetableId).toString()

    companion object {
        fun fromJson(text: String?): PortalSession? = runCatching {
            val o = JSONObject(text ?: return null)
            val source = PortalSource.fromJson(o.optJSONObject("source")) ?: return null
            PortalSession(source, o.optString("cookies"), o.optString("timetable"))
        }.getOrNull()?.takeIf { it.cookies.isNotBlank() && it.source.isSecure }
    }

    /** 调试输出也只显示站点，永远不打印 Cookie。 */
    override fun toString(): String = "PortalSession(host=${source.host}, timetable=$timetableId)"
}

/** 用保存的会话从教务系统拿整学期课表。 */
object PortalSync {

    sealed interface Outcome {
        /** [cookies] 是请求结束后该站点的最新 Cookie（服务器可能续期了会话）。 */
        data class Success(val parsed: KbParser.Parsed, val cookies: String) : Outcome {
            override fun toString() = "Success(${parsed.schedule.courses.size} courses)"
        }
        data object Expired : Outcome
        data class Failed(val message: String) : Outcome
    }

    fun fetch(session: PortalSession, http: HttpClient = HttpClient()): Outcome {
        val source = session.source.wholeTerm()
        if (!source.isSecure) return Outcome.Failed(t("只支持 HTTPS 教务网址", "Only HTTPS portals are supported"))
        http.seedCookies(source.host, session.cookies)
        val result = try {
            if (source.method == "POST") http.post(source.url, source.fields, referer = source.url) else http.get(source.url)
        } catch (e: IOException) {
            return Outcome.Failed(t("连不上教务系统，请检查网络", "Could not reach the school portal. Check your connection."))
        }
        return interpret(result, http.cookiesFor(source.host))
    }

    /** 判断教务系统的响应：会话过期（跳回登录页）、出错，还是拿到了整学期课表。 */
    internal fun interpret(result: HttpResult, cookies: String): Outcome {
        if (result.code == 401 || result.code == 403) return Outcome.Expired
        if (result.code !in 200..299) return Outcome.Failed(t("教务系统返回错误（HTTP ${result.code}）", "The portal returned an error (HTTP ${result.code})"))
        if (isLoginPage(result.body)) return Outcome.Expired
        val parsed = try {
            KbParser.parse(result.body)
        } catch (e: ParseException) {
            return Outcome.Failed(t("教务系统没有返回课表，本地课表未改动", "The portal returned no timetable; nothing was changed"))
        }
        if (parsed.filteredWeek != null) {
            return Outcome.Failed(t("教务系统只返回了第 ${parsed.filteredWeek} 周的课，本地课表未改动", "The portal only returned week ${parsed.filteredWeek}; nothing was changed"))
        }
        return Outcome.Success(parsed, cookies)
    }

    /** 登录页：有密码框而没有课表。强智是 `form#loginForm`，统一认证（CAS）页面也都有密码框。 */
    internal fun isLoginPage(html: String): Boolean {
        val doc = Jsoup.parse(html)
        val hasTimetable = doc.selectFirst("table#timetable, table#kbtable, table#Table1, div.kbcontent") != null
        return !hasTimetable && doc.selectFirst("form#loginForm, input[type=password]") != null
    }
}
