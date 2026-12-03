package com.irvingwu.huiniaotable.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.irvingwu.huiniaotable.data.AppState
import com.irvingwu.huiniaotable.data.Timetable
import com.irvingwu.huiniaotable.data.TimetableEdits
import com.irvingwu.huiniaotable.data.TimetableRepository
import com.irvingwu.huiniaotable.t
import com.irvingwu.huiniaotable.ui.icons.AppIcons
import com.irvingwu.huiniaotable.ui.timetable.ConfirmDialog
import com.irvingwu.huiniaotable.ui.timetable.applyEdit
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

private sealed interface NameRequest {
    data object Create : NameRequest
    data class Rename(val table: Timetable) : NameRequest
    data class Duplicate(val table: Timetable) : NameRequest
}

/**
 * 多课表管理：每个学期一张，开学日期、调课记录互不串扰。
 * 也在这里调整当前课表的教学周数与每天节数（手动建表时需要）。
 */
@Composable
fun TimetablesScreen(state: AppState, onBack: () -> Unit) {
    var nameRequest by remember { mutableStateOf<NameRequest?>(null) }
    var confirmDelete by remember { mutableStateOf<Timetable?>(null) }
    val active = state.timetable
    SubPage(t("我的课表", "Timetables"), onBack) { insets ->
        LazyColumn(Modifier.fillMaxSize().padding(insets).testTag("timetables_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item { SmallTitle(text = t("全部课表", "All timetables")) }
            items(state.library.timetables, key = { it.id }) { table ->
                val isActive = table.id == active?.id
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    BasicComponent(
                        title = table.name,
                        summary = listOfNotNull(
                            if (isActive) t("正在使用", "In use") else null,
                            t("${table.courses.size} 门课", "${table.courses.size} classes"),
                            table.termStart?.let { t("开学 $it", "Starts $it") },
                        ).joinToString(" · "),
                        onClick = { TimetableRepository.switchTimetable(table.id) },
                        endActions = {
                            Row {
                                IconButton(onClick = { nameRequest = NameRequest.Rename(table) }) { Icon(AppIcons.Rename, t("重命名", "Rename"), Modifier.size(20.dp)) }
                                IconButton(onClick = { nameRequest = NameRequest.Duplicate(table) }) { Icon(AppIcons.ContentCopy, t("复制", "Duplicate"), Modifier.size(20.dp)) }
                                IconButton(onClick = { confirmDelete = table }) { Icon(AppIcons.Delete, t("删除", "Delete"), Modifier.size(20.dp)) }
                            }
                        },
                    )
                }
            }
            item {
                TextButton(text = t("新建空白课表", "New blank timetable"), onClick = { nameRequest = NameRequest.Create },
                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColorsPrimary())
            }
            if (active != null) item {
                SmallTitle(text = t("当前课表规模", "Current timetable size"))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CountRow(t("教学周数", "Teaching weeks"), active.weekCount, 1..Timetable.MAX_WEEKS) { n ->
                            applyEdit(t("教学周数改为 $n", "Set $n weeks")) { TimetableEdits.setWeekCount(it, n) }
                        }
                        CountRow(t("每天节数", "Periods per day"), active.periodCount, 1..Timetable.MAX_PERIODS) { n ->
                            applyEdit(t("每天节数改为 $n", "Set $n periods")) { TimetableEdits.setPeriodCount(it, n) }
                        }
                    }
                }
            }
        }
    }

    nameRequest?.let { request ->
        NameDialog(
            title = when (request) {
                NameRequest.Create -> t("新建课表", "New timetable")
                is NameRequest.Rename -> t("重命名", "Rename")
                is NameRequest.Duplicate -> t("复制课表", "Duplicate timetable")
            },
            initial = when (request) {
                NameRequest.Create -> t("新课表", "New timetable")
                is NameRequest.Rename -> request.table.name
                is NameRequest.Duplicate -> t("${request.table.name} 副本", "${request.table.name} copy")
            },
            onDismiss = { nameRequest = null },
            onConfirm = { name ->
                when (request) {
                    NameRequest.Create -> TimetableRepository.createTimetable(name)
                    is NameRequest.Rename -> TimetableRepository.renameTimetable(request.table.id, name)
                    is NameRequest.Duplicate -> TimetableRepository.createTimetable(name, copyFrom = request.table.id)
                }
                nameRequest = null
            },
        )
    }
    ConfirmDialog(
        show = confirmDelete != null,
        title = t("删除「${confirmDelete?.name}」？", "Delete \"${confirmDelete?.name}\"?"),
        message = t("课表、开学日期和调课记录将永久删除，无法撤销。建议先在设置里导出备份。",
            "The timetable, its start date and moves will be permanently deleted. Consider exporting a backup first."),
        confirm = t("删除", "Delete"),
        onConfirm = { confirmDelete?.let { TimetableRepository.deleteTimetable(it.id) }; confirmDelete = null },
        onDismiss = { confirmDelete = null },
    )
}

@Composable
private fun CountRow(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        TextButton(text = "−", onClick = { onChange(value - 1) }, enabled = value > range.first, modifier = Modifier.size(44.dp),
            insideMargin = PaddingValues(0.dp))
        Text(value.toString(), modifier = Modifier.padding(horizontal = 12.dp), color = MiuixTheme.colorScheme.onSurface)
        TextButton(text = "+", onClick = { onChange(value + 1) }, enabled = value < range.last, modifier = Modifier.size(44.dp),
            insideMargin = PaddingValues(0.dp))
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    WindowDialog(show = true, title = title, onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, label = t("名称", "Name"),
                modifier = Modifier.fillMaxWidth().testTag("timetable_name"))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = t("取消", "Cancel"), onClick = onDismiss, modifier = Modifier.weight(1f))
                TextButton(text = t("确定", "OK"), enabled = name.isNotBlank(), onClick = { onConfirm(name.trim()) },
                    modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
            }
        }
    }
}
