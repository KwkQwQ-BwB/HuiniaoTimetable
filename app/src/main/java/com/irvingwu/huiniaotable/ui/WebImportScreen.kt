package com.irvingwu.huiniaotable.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.irvingwu.huiniaotable.data.AppState
import com.irvingwu.huiniaotable.data.ImportDiff
import com.irvingwu.huiniaotable.data.ImportMode
import com.irvingwu.huiniaotable.data.withCourseIds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.irvingwu.huiniaotable.data.KbParser
import com.irvingwu.huiniaotable.data.ParseException
import com.irvingwu.huiniaotable.data.PortalSession
import com.irvingwu.huiniaotable.data.PortalSource
import com.irvingwu.huiniaotable.data.PortalSync
import com.irvingwu.huiniaotable.data.TimetableRepository
import com.irvingwu.huiniaotable.data.TimetableFile
import com.irvingwu.huiniaotable.t
import com.irvingwu.huiniaotable.ui.icons.AppIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebImportScreen(state: AppState, onBack: () -> Unit, onSave: suspend (KbParser.Parsed, String, ImportMode, PortalSession?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf(state.jwxtBaseUrl) }
    var site by rememberSaveable { mutableStateOf<String?>(null) }
    var host by remember { mutableStateOf("") }
    var browser by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<KbParser.Parsed?>(null) }
    var session by remember { mutableStateOf<PortalSession?>(null) }
    fun read(parse: () -> KbParser.Parsed) {
        busy = true
        error = null
        scope.launch {
            try { preview = withContext(Dispatchers.IO) { parse() } }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { error = failure.localizedMessage ?: t("无法读取课表", "Could not read timetable") }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) read {
            session = null
            context.contentResolver.openInputStream(uri)?.use { TimetableFile.parse(it) }
                ?: error(t("文件无法打开", "Could not open file"))
        }
    }
    fun back() {
        when {
            busy -> Unit
            preview != null -> preview = null
            browser?.canGoBack() == true -> browser?.goBack()
            site != null -> { site = null; error = null }
            else -> onBack()
        }
    }
    BackHandler { back() }
    Scaffold(topBar = {
        TopAppBar(title = if (site == null) t("导入课表", "Import timetable") else t("教务网页", "School portal"),
            subtitle = if (site != null) host else "",
            navigationIcon = { IconButton(onClick = ::back) { Icon(AppIcons.ArrowBack, t("返回", "Back")) } })
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            error?.let { Text(it, color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            val target = site
            if (target == null) Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                SmallTitle(text = t("学校教务系统", "School portal"))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextField(value = address, onValueChange = { address = it }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), label = t("学校网址", "School URL"), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        Text(t("登录后打开学期课表，再读取当前页面。", "Sign in and open the semester timetable before reading the page."),
                            style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        TextButton(text = t("打开教务网页", "Open school portal"), colors = ButtonDefaults.textButtonColorsPrimary(), enabled = address.isNotBlank() && !busy,
                            onClick = {
                                val input = address.trim()
                                val uri = Uri.parse(if ("://" in input) input else "https://$input")
                                if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) {
                                    error = t("请输入学校的 HTTPS 网址；旧版 HTTP 系统可用文件导入。", "Enter an HTTPS URL, or import a file from an HTTP-only portal.")
                                } else { error = null; host = uri.host.orEmpty(); site = uri.toString() }
                            }, modifier = Modifier.fillMaxWidth())
                    }
                }
                SmallTitle(text = t("本地文件", "Local file"))
                Card(Modifier.fillMaxWidth()) {
                    ArrowPreference(title = t("选择课表文件", "Choose a timetable file"), summary = "HTML / XLSX",
                        startAction = { PreferenceIcon(AppIcons.FileUpload) },
                        enabled = !busy, onClick = { picker.launch(arrayOf("text/html", "application/xhtml+xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel")) })
                }
            } else {
                AndroidView(modifier = Modifier.fillMaxWidth().weight(1f), factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                host = url?.let { Uri.parse(it).host }.orEmpty(); loading = true; error = null
                            }
                            override fun onPageFinished(view: WebView, url: String?) { loading = false }
                            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                                if (request.isForMainFrame) { error = failure.description.toString(); loading = false }
                            }
                        }
                        browser = this
                        restoreSavedLogin(target)
                        loadUrl(target)
                    }
                }, onRelease = { browser = null; it.stopLoading(); it.destroy() })
                TextButton(text = t("读取当前课表", "Read timetable"), colors = ButtonDefaults.textButtonColorsPrimary(), enabled = !loading && !busy && browser != null,
                    modifier = Modifier.fillMaxWidth().padding(12.dp), onClick = {
                        busy = true
                        browser?.evaluateJavascript(CAPTURE_TABLES) { raw ->
                            val capture = (JSONTokener(raw).nextValue() as? String)?.let { runCatching { JSONObject(it) }.getOrNull() }
                            val source = PortalSource.fromJson(capture?.optJSONObject("source"))
                            val cookies = source?.let { CookieManager.getInstance().getCookie(it.url) }
                            val login = if (source != null && source.isSecure && !cookies.isNullOrBlank()) PortalSession(source, cookies, "") else null
                            read {
                                val html = capture?.optString("html")
                                require(!html.isNullOrEmpty()) { t("未找到可读取的课表，请打开学期课表或导入导出文件。", "Open the semester timetable or import an exported file.") }
                                val (parsed, latest) = wholeTerm(KbParser.parse(html), login)
                                session = latest
                                parsed
                            }
                        }
                    })
            }
        }
    }
    preview?.let { parsed ->
        val schedule = remember(parsed) { parsed.schedule.withCourseIds() }
        val existing = state.timetable?.courses.orEmpty()
        val diff = remember(parsed, existing) { ImportDiff.of(existing, schedule.courses) }
        fun save(mode: ImportMode) {
            busy = true
            scope.launch {
                try { onSave(parsed, site?.let { Uri.parse(it).buildUpon().clearQuery().fragment(null).build().toString() }.orEmpty(), mode, session); onBack() }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) { error = failure.localizedMessage; preview = null }
                finally { busy = false }
            }
        }
        WindowDialog(show = true, title = t("核对导入结果", "Review import"), onDismissRequest = { if (!busy) preview = null }) {
            val names = schedule.courses.map { it.name }.distinct()
            Text(t("${names.size} 门课程 · ${schedule.courses.size} 个时段 · 至第 ${schedule.lastTeachingWeek} 周",
                "${names.size} courses · ${schedule.courses.size} slots · through week ${schedule.lastTeachingWeek}"), fontWeight = FontWeight.Medium)
            if (existing.isNotEmpty()) Text(
                t("与当前课表相比：新增 ${diff.added} · 移除 ${diff.removed} · 不变 ${diff.kept}" + if (diff.manualKept > 0) " · 手动课程 ${diff.manualKept} 门保留" else "",
                    "Compared with now: ${diff.added} new · ${diff.removed} removed · ${diff.kept} unchanged" + if (diff.manualKept > 0) " · ${diff.manualKept} manual kept" else ""),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(top = 4.dp),
            )
            Column(Modifier.padding(vertical = 8.dp).heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                schedule.courses.forEach { c ->
                    Column {
                        Text(c.name, fontWeight = FontWeight.Medium)
                        Text(listOfNotNull(c.dayText, c.slotText, c.weekText, c.teacher, c.room, c.attribute).joinToString(" · "),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
                    }
                }
                if (schedule.unscheduled.isNotEmpty()) Text(t("另有 ${schedule.unscheduled.size} 门无课表课程", "${schedule.unscheduled.size} unscheduled courses"),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
            }
            if (existing.isNotEmpty()) Text(t("更新当前课表会保留手动添加的课程，以及未变化课程的调课记录。", "Updating keeps manually added classes and moves of unchanged classes."),
                fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(text = t("取消", "Cancel"), enabled = !busy, onClick = { preview = null }, modifier = Modifier.weight(1f))
                    TextButton(text = if (existing.isEmpty()) t("导入", "Import") else t("更新当前课表", "Update current"),
                        colors = ButtonDefaults.textButtonColorsPrimary(), enabled = !busy, onClick = { save(ImportMode.UpdateActive) }, modifier = Modifier.weight(1f))
                }
                if (existing.isNotEmpty()) TextButton(text = t("另存为新课表（换学期）", "Save as new timetable (new term)"), enabled = !busy,
                    onClick = { save(ImportMode.NewTimetable) }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * 强智「周次」选了某一周时，页面上只有那一周的课。这时用网页的登录 Cookie 重新请求「(全部)」周次的整学期课表；
 * 做不到（HTTP 页面、没有 Cookie、会话过期）就报错，绝不只导入一周。
 */
private fun wholeTerm(parsed: KbParser.Parsed, login: PortalSession?): Pair<KbParser.Parsed, PortalSession?> {
    val week = parsed.filteredWeek ?: return parsed to login
    val hint = t("当前页面只显示第 $week 周的课。请在「周次」里选「(全部)」后再读取。", "This page only shows week $week. Choose \"(全部)\" (all weeks) and read again.")
    return when (val outcome = login?.let { PortalSync.fetch(it) }) {
        is PortalSync.Outcome.Success -> outcome.parsed to login.copy(cookies = outcome.cookies.ifBlank { login.cookies })
        PortalSync.Outcome.Expired -> throw ParseException(t("登录已过期，请重新登录后再读取。", "Your sign-in expired. Sign in again and read.") )
        is PortalSync.Outcome.Failed -> throw ParseException(outcome.message + "\n" + hint)
        null -> throw ParseException(hint)
    }
}

/** WebView 里没有该站点的 Cookie 时，用本机加密保存的登录会话恢复，免去重新登录。 */
private fun restoreSavedLogin(url: String) {
    val manager = CookieManager.getInstance()
    if (!manager.getCookie(url).isNullOrBlank()) return
    TimetableRepository.savedCookiesFor(url)?.split(';')?.map { it.trim() }?.filter { '=' in it }?.forEach { manager.setCookie(url, it) }
}

private const val CAPTURE_TABLES = """
(function() {
  const parts = [];
  let source = null;
  function collect(doc) {
    if (!source && doc.querySelector('table#timetable, div.kbcontent, select[name=zc], select[name=xnxq01id]')) {
      const select = doc.querySelector('select[name=zc], select[name=xnxq01id]');
      const form = (select && select.form) || doc.getElementById('Form1');
      if (form) {
        const fields = {};
        for (const [key, value] of new FormData(form)) if (typeof value === 'string') fields[key] = value;
        source = { url: form.action || doc.URL, method: (form.method || 'get').toUpperCase(), fields };
      } else source = { url: doc.URL, method: 'GET', fields: {} };
    }
    for (const el of doc.querySelectorAll('table,select')) {
      if (el.parentElement?.closest('table') && el.tagName === 'TABLE') continue;
      if (el.tagName === 'SELECT') {
        const copy = el.cloneNode(true);
        Array.from(copy.options).forEach((o, i) => o.toggleAttribute('selected', el.options[i].selected));
        parts.unshift(copy.outerHTML);
      } else parts.push(el.outerHTML);
    }
    for (const frame of doc.querySelectorAll('iframe,frame')) {
      try { if (frame.contentDocument) collect(frame.contentDocument); } catch (_) {}
    }
  }
  collect(document);
  return JSON.stringify({ html: parts.join(''), source });
})()
"""
