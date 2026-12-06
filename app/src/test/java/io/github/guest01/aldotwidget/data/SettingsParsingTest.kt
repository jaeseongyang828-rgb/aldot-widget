package io.github.guest01.aldotwidget.data

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsParsingTest {

    @Test
    fun `처음 설치하면 기본값`() {
        assertEquals(AppSettings(RefreshInterval.HOUR_1, onboardingCompleted = false, ThemeColor.BLUE), appSettingsFrom(emptyPreferences()))
    }

    @Test
    fun `저장한 값을 그대로 읽는다`() {
        val prefs = mutablePreferencesOf(
            SettingsKeys.INTERVAL to "MINUTES_30",
            SettingsKeys.ONBOARDING_COMPLETED to true,
            SettingsKeys.THEME_COLOR to "ORANGE",
        )
        assertEquals(AppSettings(RefreshInterval.MINUTES_30, onboardingCompleted = true, ThemeColor.ORANGE), appSettingsFrom(prefs))
    }

    @Test
    fun `예전 버전이 저장한, 지금은 없는 값은 기본값으로`() {
        // 3시간 주기는 로그인이 2시간이면 풀려서 없앴다. 그 전에 고른 사람의 설정이 남아 있을 수 있다
        val prefs = mutablePreferencesOf(SettingsKeys.INTERVAL to "HOURS_3", SettingsKeys.THEME_COLOR to "CORAL")
        val settings = appSettingsFrom(prefs)
        assertEquals(RefreshInterval.DEFAULT, settings.refreshInterval)
        assertEquals(ThemeColor.DEFAULT, settings.themeColor)
    }

    @Test
    fun `무지개 색은 ARGB로 저장하고, 없으면 null이다`() {
        // v1.4.0까지 저장된 설정에는 키가 없다
        assertEquals(null, appSettingsFrom(emptyPreferences()).customColorArgb)
        assertEquals(null, appSettingsFrom(mutablePreferencesOf(SettingsKeys.THEME_COLOR to "BLUE")).customColorArgb)

        val argb = 0xFFFF8800.toInt()
        assertEquals(argb, appSettingsFrom(mutablePreferencesOf(SettingsKeys.CUSTOM_COLOR to argb)).customColorArgb)
        // 흰색도 그대로 (0으로 읽히거나 사라지지 않아야 한다)
        assertEquals(0xFFFFFFFF.toInt(), appSettingsFrom(mutablePreferencesOf(SettingsKeys.CUSTOM_COLOR to 0xFFFFFFFF.toInt())).customColorArgb)
        // 옛 테마 색은 커스텀 색이 없을 때의 기본값으로 남는다
        assertEquals(ThemeColor.ORANGE, appSettingsFrom(mutablePreferencesOf(SettingsKeys.THEME_COLOR to "ORANGE", SettingsKeys.CUSTOM_COLOR to argb)).themeColor)
    }

    @Test
    fun `12색은 모두 저장한 이름 그대로 읽힌다`() {
        // v1.4.0에서 4색에서 12색으로 늘어난 색들도 이름으로 저장된다
        for (color in ThemeColor.entries) {
            val prefs = mutablePreferencesOf(SettingsKeys.THEME_COLOR to color.name)
            assertEquals(color, appSettingsFrom(prefs).themeColor)
        }
        assertEquals(ThemeColor.SLATE, appSettingsFrom(mutablePreferencesOf(SettingsKeys.THEME_COLOR to "SLATE")).themeColor)
    }
}
