package com.irvingwu.huiniaotable.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.irvingwu.huiniaotable.data.ThemeMode
import com.irvingwu.huiniaotable.data.UiPrefs
import com.irvingwu.huiniaotable.ui.compat.LocalContentColor
import com.irvingwu.huiniaotable.ui.compat.LocalTextStyle
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** 当前的个性化设置，课表等组件据此决定密度、卡片样式、时间格式。 */
val LocalUiPrefs = staticCompositionLocalOf { UiPrefs() }

/**
 * 应用主题：基于 Miuix（HyperOS 设计语言）的 Monet 色彩引擎。
 *
 * - 动态取色开启（Android 12+）：从壁纸取色；
 * - 关闭时：以用户选择的强调色为种子生成整套浅 / 深色方案，保证所有组件色彩协调；
 * - 字号缩放叠加在系统字号之上。
 */
@Composable
fun HuiniaoTimetableTheme(
    prefs: UiPrefs = UiPrefs(),
    content: @Composable () -> Unit,
) {
    val dark = when (prefs.themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val wallpaper = prefs.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val controller = remember(dark, wallpaper, prefs.accent) {
        ThemeController(
            colorSchemeMode = if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
            keyColor = if (wallpaper) null else Color(prefs.accent.toInt()),
            isDark = dark,
        )
    }
    val density = LocalDensity.current
    val scaled = remember(density, prefs.textScale) { Density(density.density, density.fontScale * prefs.textScale) }

    MiuixTheme(controller = controller) {
        CompositionLocalProvider(
            LocalDensity provides scaled,
            LocalUiPrefs provides prefs,
            LocalTextStyle provides MiuixTheme.textStyles.body1,
            LocalContentColor provides MiuixTheme.colorScheme.onBackground,
            content = content,
        )
    }
}
