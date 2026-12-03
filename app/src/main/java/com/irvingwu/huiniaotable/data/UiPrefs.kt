package com.irvingwu.huiniaotable.data

import com.irvingwu.huiniaotable.t
import org.json.JSONObject

enum class ThemeMode {
    System, Light, Dark;

    val label: String
        get() = when (this) {
            System -> t("跟随系统", "System")
            Light -> t("浅色", "Light")
            Dark -> t("深色", "Dark")
        }
}

/** 课表行高（dp）。 */
enum class Density(val rowHeightDp: Int) {
    Compact(52), Comfortable(64), Spacious(80);

    val label: String
        get() = when (this) {
            Compact -> t("紧凑", "Compact")
            Comfortable -> t("适中", "Comfortable")
            Spacious -> t("宽松", "Spacious")
        }
}

enum class CardStyle {
    Filled, Tinted, Outlined;

    val label: String
        get() = when (this) {
            Filled -> t("色块", "Filled")
            Tinted -> t("色条", "Tinted")
            Outlined -> t("描边", "Outlined")
        }
}

enum class TimeFormat {
    H24, H12;

    val label: String get() = if (this == H24) t("24 小时制", "24-hour") else t("12 小时制", "12-hour")

    /** 把 "13:05" 转成当前格式。 */
    fun format(hhmm: String): String {
        if (this == H24) return hhmm
        val minutes = ClassTimes.parseTimeToMinutes(hhmm) ?: return hhmm
        val h = minutes / 60
        val m = minutes % 60
        val suffix = if (h < 12) "AM" else "PM"
        val h12 = (h % 12).let { if (it == 0) 12 else it }
        return "%d:%02d %s".format(h12, m, suffix)
    }
}

/** 课表打开时显示的视图。 */
enum class BoardView {
    Week, Day;

    val label: String get() = if (this == Week) t("周视图", "Week") else t("日视图", "Day")
}

/** 预置强调色（ARGB）。第一项是灰鸟品牌青。 */
val ACCENT_PRESETS: List<Long> = listOf(
    0xFF2E7D8C, 0xFF3A6FF7, 0xFF6750A4, 0xFFB3261E, 0xFFE8710A, 0xFF2E7D32, 0xFF8C5A2E, 0xFF5F6368,
)

/** 界面与课表的个性化设置。全部有合理默认值，可一键恢复。 */
data class UiPrefs(
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val accent: Long = ACCENT_PRESETS.first(),
    val textScale: Float = 1f,
    val density: Density = Density.Comfortable,
    val cardStyle: CardStyle = CardStyle.Filled,
    val showRoom: Boolean = true,
    val showTeacher: Boolean = false,
    val showPeriodTimes: Boolean = true,
    val timeFormat: TimeFormat = TimeFormat.H24,
    val weekendMode: WeekendMode = WeekendMode.Auto,
    val hideLastTwo: Boolean = false,
    val defaultView: BoardView = BoardView.Week,
    val editScope: EditScope = EditScope.ThisWeek,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("themeMode", themeMode.name)
        put("dynamicColor", dynamicColor)
        put("accent", accent)
        put("textScale", textScale.toDouble())
        put("density", density.name)
        put("cardStyle", cardStyle.name)
        put("showRoom", showRoom)
        put("showTeacher", showTeacher)
        put("showPeriodTimes", showPeriodTimes)
        put("timeFormat", timeFormat.name)
        put("weekendMode", weekendMode.name)
        put("hideLastTwo", hideLastTwo)
        put("defaultView", defaultView.name)
        put("editScope", editScope.name)
    }

    companion object {
        val TEXT_SCALES = listOf(0.85f, 1f, 1.15f, 1.3f)

        /** 未知或越界的值退回默认，旧版 / 手改过的备份也能安全读入。 */
        fun fromJson(o: JSONObject?, fallback: UiPrefs = UiPrefs()): UiPrefs {
            if (o == null) return fallback
            fun <E : Enum<E>> enum(name: String, values: Array<E>, default: E) =
                values.firstOrNull { it.name == o.optString(name) } ?: default
            return UiPrefs(
                themeMode = enum("themeMode", ThemeMode.entries.toTypedArray(), fallback.themeMode),
                dynamicColor = o.optBoolean("dynamicColor", fallback.dynamicColor),
                accent = o.optLong("accent", fallback.accent).let { if (it ushr 24 == 0xFFL) it else fallback.accent },
                textScale = o.optDouble("textScale", fallback.textScale.toDouble()).toFloat().coerceIn(0.8f, 1.4f),
                density = enum("density", Density.entries.toTypedArray(), fallback.density),
                cardStyle = enum("cardStyle", CardStyle.entries.toTypedArray(), fallback.cardStyle),
                showRoom = o.optBoolean("showRoom", fallback.showRoom),
                showTeacher = o.optBoolean("showTeacher", fallback.showTeacher),
                showPeriodTimes = o.optBoolean("showPeriodTimes", fallback.showPeriodTimes),
                timeFormat = enum("timeFormat", TimeFormat.entries.toTypedArray(), fallback.timeFormat),
                weekendMode = enum("weekendMode", WeekendMode.entries.toTypedArray(), fallback.weekendMode),
                hideLastTwo = o.optBoolean("hideLastTwo", fallback.hideLastTwo),
                defaultView = enum("defaultView", BoardView.entries.toTypedArray(), fallback.defaultView),
                editScope = enum("editScope", EditScope.entries.toTypedArray(), fallback.editScope),
            )
        }
    }
}
