package com.irvingwu.huiniaotable.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.irvingwu.huiniaotable.R
import com.irvingwu.huiniaotable.t
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 空课表：导入是主路径，手动建课是次要入口（学校不适配、实验课漏导时）。 */
@Composable
fun EmptySchedulePlaceholder(
    hasData: Boolean,
    onImport: () -> Unit,
    onCreate: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize().padding(32.dp).testTag("empty_schedule"), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Image(painterResource(R.drawable.ic_app_logo), null, Modifier.size(72.dp))
        Spacer(Modifier.height(20.dp))
        Text(if (hasData) t("暂无排课", "No scheduled classes") else t("导入你的课表", "Import your timetable"),
            style = MiuixTheme.textStyles.title2, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(t("从学校教务网页或本地课表文件导入，也可以手动添加课程。", "Use your school's timetable page or a saved file, or add classes yourself."),
            style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        TextButton(colors = ButtonDefaults.textButtonColorsPrimary(), text = t("导入课表", "Import timetable"), onClick = onImport,
            modifier = Modifier.testTag("empty_import"))
        if (onCreate != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(text = t("手动添加课程", "Add a class manually"), onClick = onCreate, modifier = Modifier.testTag("empty_create"))
        }
    }
}
