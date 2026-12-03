package com.irvingwu.huiniaotable

import com.irvingwu.huiniaotable.data.CardStyle
import com.irvingwu.huiniaotable.data.Density
import com.irvingwu.huiniaotable.data.EditScope
import com.irvingwu.huiniaotable.data.ThemeMode
import com.irvingwu.huiniaotable.data.TimeFormat
import com.irvingwu.huiniaotable.data.UiPrefs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class UiPrefsTest {
    @Test
    fun `设置往返`() {
        val prefs = UiPrefs(themeMode = ThemeMode.Dark, dynamicColor = false, accent = 0xFF3A6FF7, textScale = 1.15f, density = Density.Compact,
            cardStyle = CardStyle.Outlined, showTeacher = true, timeFormat = TimeFormat.H12, editScope = EditScope.AllWeeks)
        assertEquals(prefs, UiPrefs.fromJson(prefs.toJson()))
    }

    @Test
    fun `未知或越界的值退回默认`() {
        val bad = JSONObject().put("themeMode", "Purple").put("textScale", 9.0).put("accent", 0x123456L).put("density", 3)
        val prefs = UiPrefs.fromJson(bad)
        assertEquals(ThemeMode.System, prefs.themeMode)
        assertEquals(1.4f, prefs.textScale)
        assertEquals(UiPrefs().accent, prefs.accent)
        assertEquals(Density.Comfortable, prefs.density)
    }

    @Test
    fun `12 小时制`() {
        assertEquals("8:00 AM", TimeFormat.H12.format("08:00"))
        assertEquals("12:30 PM", TimeFormat.H12.format("12:30"))
        assertEquals("12:05 AM", TimeFormat.H12.format("00:05"))
        assertEquals("13:05", TimeFormat.H24.format("13:05"))
    }
}
