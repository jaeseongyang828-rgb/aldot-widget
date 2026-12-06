package io.github.guest01.aldotwidget.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import java.io.IOException

/**
 * 자동 갱신 주기. 많은 사람이 쓰면 알닷 서버 부담이 커서 기본값은 보수적으로 1시간.
 * (알닷 자체도 "전산 반영이 늦을 수 있다"고 안내해서 30분보다 자주 조회해도 얻는 게 적다)
 * WorkManager 주기 작업의 최소 주기는 15분이다.
 *
 * 상한: 알닷의 refreshToken 쿠키는 발급 후 2시간이면 만료된다(실측). 2시간 안에 한 번은 갱신해야
 * 로그인이 이어지므로 2시간 이상의 주기는 두지 않는다. (저장된 값이 목록에 없으면 기본값으로 돌아간다)
 */
enum class RefreshInterval(val minutes: Long, val label: String) {
    MINUTES_30(30, "30분"),
    HOUR_1(60, "1시간");

    companion object {
        val DEFAULT = HOUR_1
    }
}

/**
 * 테마 색. 앱과 홈 화면 위젯이 함께 쓴다 (v1.4.0에서 4색 → 12색).
 * day: 밝은 화면의 강조색이자 버튼 바탕(흰 글자가 읽히는 진한 색).
 * night: 어두운 화면에서 글자·막대에 쓰는 같은 계열의 밝은 색.
 * 대비를 시안에서 확인한 색들이라, 아무 색이나 고르는 대신 이 중에서만 고르게 한다.
 * (day 색은 흰 글자 대비 5:1 이상, night 색은 어두운 바탕(#101318) 대비 7:1 이상)
 */
@Serializable
enum class ThemeColor(val label: String, val day: Long, val night: Long) {
    BLUE("파랑", 0xFF1B64DA, 0xFF7FB0FF),
    SKY("하늘", 0xFF0A6E9E, 0xFF7CD0F0),
    MINT("민트", 0xFF0B7A6E, 0xFF66E0CE),
    GREEN("초록", 0xFF0B7A55, 0xFF5FD3A6),
    LIME("연두", 0xFF5A6E00, 0xFFCDE86B),
    AMBER("노랑", 0xFF8A5A00, 0xFFFFD166),
    ORANGE("주황", 0xFFC2410C, 0xFFFF9F70),
    RED("빨강", 0xFFC0242C, 0xFFFF8A8A),
    PINK("분홍", 0xFFC2185B, 0xFFFF9ECB),
    PURPLE("보라", 0xFF5B47D6, 0xFFA99BFF),
    INDIGO("남색", 0xFF39409E, 0xFFAAB0FF),
    SLATE("회색", 0xFF4E5968, 0xFFB0B8C1);

    companion object {
        val DEFAULT = BLUE
    }
}

data class AppSettings(
    val refreshInterval: RefreshInterval = RefreshInterval.DEFAULT,
    /** 첫 로그인 뒤 단계별 안내(알림·배터리·위젯)를 끝냈는지. 한 번만 보여 준다. */
    val onboardingCompleted: Boolean = false,
    /** 옛 팔레트 색. 커스텀 색이 없을 때의 기본값으로 남겨 둔다 (JSON·저장 이름 호환) */
    val themeColor: ThemeColor = ThemeColor.DEFAULT,
    /**
     * 사용자가 무지개 슬라이더·빠른 버튼으로 고른 색 (v1.4.1). null이면 [themeColor]를 쓴다.
     * 위젯과 앱 화면 모두 day/night 구분 없이 이 색 하나를 그린다 (WidgetStyle.appAccent).
     */
    val customColorArgb: Int? = null,
)

/**
 * 저장된 값 → 설정. 저장된 이름이 지금 목록에 없으면(예: 없어진 "3시간" 주기, 바뀐 색 이름) 기본값으로 돌아간다.
 * 안드로이드 없이 테스트할 수 있게 저장소와 분리했다.
 */
internal fun appSettingsFrom(prefs: Preferences) = AppSettings(
    refreshInterval = prefs[SettingsKeys.INTERVAL]
        ?.let { name -> RefreshInterval.entries.firstOrNull { it.name == name } }
        ?: RefreshInterval.DEFAULT,
    onboardingCompleted = prefs[SettingsKeys.ONBOARDING_COMPLETED] ?: false,
    themeColor = prefs[SettingsKeys.THEME_COLOR]
        ?.let { name -> ThemeColor.entries.firstOrNull { it.name == name } }
        ?: ThemeColor.DEFAULT,
    customColorArgb = prefs[SettingsKeys.CUSTOM_COLOR],
)

internal object SettingsKeys {
    val INTERVAL = stringPreferencesKey("refresh_interval")
    val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    val THEME_COLOR = stringPreferencesKey("theme_color")
    val CUSTOM_COLOR = intPreferencesKey("custom_color_argb")
    val DEMO_MODE = booleanPreferencesKey("demo_mode")
    val SESSION_EXTENDED_AT = longPreferencesKey("session_extended_at")
}

// 사용량(usage)과 다른 파일에 저장한다. 로그아웃할 때 사용량은 지우지만 설정은 남긴다.
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * [UsageSync]가 쓰는 설정. 단위 시험에서 가짜 설정으로 바꿔 끼울 수 있게 인터페이스로 둔다 (v1.2.1).
 */
interface SyncSettings {
    suspend fun demoMode(): Boolean
    suspend fun sessionExtendedAt(): Long
    suspend fun setSessionExtendedAt(epochMillis: Long)
}

class SettingsStore(context: Context) : SyncSettings {

    private val dataStore = context.applicationContext.settingsDataStore

    val settings: Flow<AppSettings> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map(::appSettingsFrom)

    suspend fun current(): AppSettings = settings.first()

    suspend fun setRefreshInterval(interval: RefreshInterval) {
        dataStore.edit { it[SettingsKeys.INTERVAL] = interval.name }
    }

    suspend fun setThemeColor(color: ThemeColor) {
        dataStore.edit { it[SettingsKeys.THEME_COLOR] = color.name }
    }

    /** 무지개 슬라이더로 고른 색을 저장한다. null이면 옛 테마 색([ThemeColor])으로 돌아간다 */
    suspend fun setCustomColorArgb(argb: Int?) {
        dataStore.edit { prefs ->
            if (argb == null) prefs.remove(SettingsKeys.CUSTOM_COLOR) else prefs[SettingsKeys.CUSTOM_COLOR] = argb
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean = true) {
        dataStore.edit { it[SettingsKeys.ONBOARDING_COMPLETED] = completed }
    }

    /**
     * 샘플 데이터 모드: 알닷 서버 대신 가짜 데이터로 앱과 위젯을 그린다 (화면 확인용).
     * 개발용 앱에만 있는 DemoReceiver(src/debug)로만 켤 수 있다. 배포용 앱에서는 항상 false.
     */
    override suspend fun demoMode(): Boolean = dataStore.data.first()[SettingsKeys.DEMO_MODE] ?: false

    suspend fun setDemoMode(on: Boolean) {
        dataStore.edit { it[SettingsKeys.DEMO_MODE] = on }
    }

    /** 로그인을 마지막으로 연장한 시각 (epoch 밀리초). 로그인 전이거나 만료됐으면 0 */
    override suspend fun sessionExtendedAt(): Long = dataStore.data.first()[SettingsKeys.SESSION_EXTENDED_AT] ?: 0L

    override suspend fun setSessionExtendedAt(epochMillis: Long) {
        dataStore.edit { it[SettingsKeys.SESSION_EXTENDED_AT] = epochMillis }
    }
}
