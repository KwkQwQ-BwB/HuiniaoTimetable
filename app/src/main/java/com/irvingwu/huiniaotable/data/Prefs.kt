package com.irvingwu.huiniaotable.data

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/** 本地偏好与缓存。全部保存在应用私有目录，不对外暴露。 */
class Prefs(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences("huiniao_timetable", Context.MODE_PRIVATE)

    /** 2.0 之前的单课表缓存，仅用于迁移到课表库。 */
    val legacyScheduleJson: String? get() = sp.getString(KEY_SCHEDULE, null)
    val legacyPlacementsJson: String? get() = sp.getString(KEY_COURSE_PLACEMENTS, null)
    val legacyTermStart: LocalDate?
        get() = sp.getString(KEY_TERM_START, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    var jwxtBaseUrl: String
        get() = sp.getString(KEY_JWXT_BASE_URL, DEFAULT_JWXT_BASE_URL) ?: DEFAULT_JWXT_BASE_URL
        set(value) = sp.edit().putString(KEY_JWXT_BASE_URL, value.trim()).apply()

    /** 教务登录会话：Android Keystore 加密后的密文；Keystore 不可用时不保存（读出为 null）。 */
    var portalSession: PortalSession?
        get() = PortalSession.fromJson(SecureStore.decrypt(sp.getString(KEY_PORTAL_SESSION, null)))
        set(value) {
            val cipher = value?.let { SecureStore.encrypt(it.toJson()) }
            sp.edit().apply { if (cipher == null) remove(KEY_PORTAL_SESSION) else putString(KEY_PORTAL_SESSION, cipher) }.apply()
        }

    /** 打开 App 时用保存的登录会话自动同步课表。 */
    var autoSync: Boolean
        get() = sp.getBoolean(KEY_AUTO_SYNC, true)
        set(value) = sp.edit().putBoolean(KEY_AUTO_SYNC, value).apply()

    var lastSyncAt: Long
        get() = sp.getLong(KEY_LAST_SYNC_AT, 0L)
        set(value) = sp.edit().putLong(KEY_LAST_SYNC_AT, value).apply()

    var scheduleConfigJson: String?
        get() = sp.getString(KEY_SCHEDULE_CONFIG, null)
        set(value) = sp.edit().putString(KEY_SCHEDULE_CONFIG, value).apply()

    var campus: Campus
        get() = sp.getString(KEY_CAMPUS, null)?.let { label -> Campus(label) } ?: Campus.Default
        set(value) = sp.edit().putString(KEY_CAMPUS, value.label).apply()

    /** 上课时间方案（哪栋楼）。为空表示用校区的默认方案。 */
    var building: CampusBuilding?
        get() = sp.getString(KEY_BUILDING, null)?.let { id -> ClassTimes.findBuilding(id) }
        set(value) = sp.edit().putString(KEY_BUILDING, value?.id).apply()

    /** 用户手动校准的「楼栋 -> 上课时间方案」。 */
    var buildingSchemesJson: String?
        get() = sp.getString(KEY_BUILDING_SCHEMES, null)
        set(value) = sp.edit().putString(KEY_BUILDING_SCHEMES, value).apply()

    /** 用户手动指定的「调休上班日 -> 补周几」。0 表示不补课。 */
    var makeupOverridesJson: String?
        get() = sp.getString(KEY_MAKEUP_OVERRIDES, null)
        set(value) = sp.edit().putString(KEY_MAKEUP_OVERRIDES, value).apply()

    var holidayJson: String?
        get() = sp.getString(KEY_HOLIDAY_JSON, null)
        set(value) = sp.edit().putString(KEY_HOLIDAY_JSON, value).apply()

    var holidayFetchedAt: Long
        get() = sp.getLong(KEY_HOLIDAY_FETCHED_AT, 0L)
        set(value) = sp.edit().putLong(KEY_HOLIDAY_FETCHED_AT, value).apply()

    /** 用户手动添加的本地假期/调休覆盖（校庆、校运会调休等）。 */
    var holidayOverridesJson: String?
        get() = sp.getString(KEY_HOLIDAY_OVERRIDES, null)
        set(value) = sp.edit().putString(KEY_HOLIDAY_OVERRIDES, value).apply()

    var holidayRegion: HolidayRegion
        get() = HolidayRegion.fromCode(sp.getString(KEY_HOLIDAY_REGION, null))
        set(value) = sp.edit().putString(KEY_HOLIDAY_REGION, value.code).apply()

    var holidaySource: HolidaySource
        get() = HolidaySource.fromCode(sp.getString(KEY_HOLIDAY_SOURCE, null))
        set(value) = sp.edit().putString(KEY_HOLIDAY_SOURCE, value.code).apply()

    var holidayCustomMirror: String
        get() = sp.getString(KEY_HOLIDAY_CUSTOM_MIRROR, "") ?: ""
        set(value) = sp.edit().putString(KEY_HOLIDAY_CUSTOM_MIRROR, value).apply()

    /** 是否开启上课实时通知（课前 15 分钟提醒 + 上课中的实时进度）。 */
    var classNotifyEnabled: Boolean
        get() = sp.getBoolean(KEY_CLASS_NOTIFY, false)
        set(value) = sp.edit().putBoolean(KEY_CLASS_NOTIFY, value).apply()

    /** 中午时段 / 午休开始节次（0 表示自动跟随相差最大的两节）。 */
    var lunchBreakSlot: Int
        get() = sp.getInt(KEY_LUNCH_BREAK_SLOT, 0)
        set(value) = sp.edit().putInt(KEY_LUNCH_BREAK_SLOT, value).apply()

    /** 界面个性化设置；首次读取时沿用旧版的动态取色、周末和隐藏末两节设置。 */
    var uiPrefs: UiPrefs
        get() = UiPrefs.fromJson(
            sp.getString(KEY_UI_PREFS, null)?.let { runCatching { JSONObject(it) }.getOrNull() },
            UiPrefs(
                dynamicColor = sp.getBoolean(KEY_DYNAMIC_COLOR, true),
                weekendMode = WeekendMode.entries.firstOrNull { it.name == sp.getString(KEY_WEEKEND_MODE, null) } ?: WeekendMode.Auto,
                hideLastTwo = sp.getBoolean(KEY_HIDE_EVENING, false),
            ),
        )
        set(value) = sp.edit().putString(KEY_UI_PREFS, value.toJson().toString()).apply()

    /** 迁移到课表库后删除旧缓存；历史版本遗留的账号/密码字段也一并清理。 */
    fun clearLegacySchedule() {
        sp.edit()
            .remove(KEY_STUDENT_ID)
            .remove(KEY_PASSWORD)
            .remove(KEY_SCHEDULE)
            .remove(KEY_LAST_REFRESH_DAY)
            .remove(KEY_FETCHED_AT)
            .remove(KEY_TERM)
            .remove(KEY_TERM_START)
            .remove(KEY_COURSE_PLACEMENTS)
            .commit()
    }

    companion object {
        const val DEFAULT_JWXT_BASE_URL = ""
        private const val KEY_JWXT_BASE_URL = "jwxt_base_url"
        private const val KEY_SCHEDULE_CONFIG = "schedule_config_json"
        private const val KEY_PORTAL_SESSION = "portal_session_encrypted"
        private const val KEY_AUTO_SYNC = "auto_sync"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"

        private const val KEY_STUDENT_ID = "student_id"
        private const val KEY_PASSWORD = "password_encrypted"
        const val KEY_SCHEDULE = "schedule_json"
        const val KEY_LAST_REFRESH_DAY = "last_refresh_day"
        const val KEY_FETCHED_AT = "fetched_at"
        const val KEY_TERM = "term"
        const val KEY_TERM_START = "term_start"
        const val KEY_CAMPUS = "campus"
        const val KEY_BUILDING = "building"
        const val KEY_BUILDING_SCHEMES = "building_schemes"
        const val KEY_WEEKEND_MODE = "weekend_mode"
        const val KEY_HOLIDAY_JSON = "holiday_json"
        const val KEY_HOLIDAY_FETCHED_AT = "holiday_fetched_at"
        const val KEY_HOLIDAY_OVERRIDES = "holiday_overrides"
        const val KEY_HOLIDAY_REGION = "holiday_region"
        const val KEY_HOLIDAY_SOURCE = "holiday_source"
        const val KEY_HOLIDAY_CUSTOM_MIRROR = "holiday_custom_mirror"
        const val KEY_MAKEUP_OVERRIDES = "makeup_overrides"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_CLASS_NOTIFY = "class_notify"
        const val KEY_LUNCH_BREAK_SLOT = "lunch_break_slot"
        const val KEY_HIDE_EVENING = "hide_evening"
        const val KEY_COURSE_PLACEMENTS = "course_placements"
        const val KEY_UI_PREFS = "ui_prefs"
    }
}
