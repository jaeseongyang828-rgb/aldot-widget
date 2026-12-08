package io.github.guest01.aldotwidget.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.guest01.aldotwidget.data.api.AldotJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import java.io.IOException

enum class SyncStatus {
    /** 아직 한 번도 조회하지 않음 */
    NEVER,
    OK,
    NEED_LOGIN,
    ERROR,
}

/** 앱 화면과 위젯이 함께 보는 상태. 마지막 성공 스냅샷과 마지막 시도 결과를 같이 들고 있다. */
@Serializable
data class UsageState(
    val snapshot: UsageSnapshot? = null,
    val status: SyncStatus = SyncStatus.NEVER,
    val errorMessage: String? = null,
    /** 직접 누른 새로고침이 진행 중이면 그 시작 시각 (위젯의 "갱신 중" 표시) */
    val refreshingSince: Long? = null,
    /** 마지막으로 새로고침을 직접 누른 시각 (3초 제한, RefreshPolicy) */
    val lastRequestedAt: Long? = null,
    /** 이 계정의 회선 목록. 마지막 조회 때 서버가 준 그대로다 */
    val lines: List<UsageLine> = emptyList(),
    /** 사용자가 고른 회선의 entrId. 없거나 목록에서 사라졌으면 첫 번째 회선을 본다 */
    val selectedEntrId: String? = null,
    /**
     * 회선별로 마지막에 받은 사용량 (v1.2.0). 키는 그 회선의 entrId다.
     * 홈 화면의 위젯마다 다른 회선을 지정해 동시에 보여 주려면, 앱에서 고른 회선(snapshot) 말고도
     * 다른 회선들의 사용량을 따로 들고 있어야 한다 (WidgetLines.kt)
     */
    val lineSnapshots: Map<String, UsageSnapshot> = emptyMap(),
    /**
     * 위젯(appWidgetId)마다 지정한 회선의 entrId (v1.2.0).
     * 값이 없으면 그 위젯은 앱에서 고른 회선(snapshot)을 따르고, 있으면 lineSnapshots에서 그 회선 값을 그린다
     */
    val widgetLines: Map<Int, String> = emptyMap(),
    /**
     * 위젯(appWidgetId)마다 `↻`를 누를 때 함께 새로고침할 회선의 entrId 집합 (v1.3.0).
     * 비어 있으면 그 위젯에 지정한 표시 회선 하나만, 표시 회선도 지정하지 않았으면 전체를 받는다
     * (WidgetLines.refreshTargetsForWidget)
     */
    val widgetRefreshLines: Map<Int, Set<String>> = emptyMap(),
    /**
     * 지금 `갱신 중`을 표시할 회선의 entrId 집합 (v1.3.0).
     * 위젯마다 체크한 회선만 받을 때 그 회선을 보여 주는 위젯만 "갱신 중"으로 바뀌게 한다.
     * 비어 있으면(앱 화면·주기 갱신·전체 갱신) 예전처럼 모든 화면·위젯이 표시한다
     */
    val refreshingLines: Set<String> = emptySet(),
    /**
     * 위젯(appWidgetId)마다 고른 막대 색 (v1.4.0).
     * 값이 없으면 그 위젯은 앱의 테마 색(settings.themeColor)을 따른다 (WidgetStyle.widgetColor)
     */
    val widgetColors: Map<Int, ThemeColor> = emptyMap(),
    /**
     * 위젯(appWidgetId)마다 무지개 슬라이더로 고른 색 ARGB (v1.4.1).
     * 값이 있으면 [widgetColors]보다 먼저 쓰고 day/night 모두 이 색을 그린다 (WidgetStyle.widgetAccent)
     */
    val widgetCustomColors: Map<Int, Int> = emptyMap(),
    /**
     * 위젯(appWidgetId)마다 지정한 배경 불투명도 0..100 (v1.4.0). 기본값 100 = 완전 불투명.
     * 값이 없으면 100으로 본다 (WidgetStyle.widgetOpacity)
     */
    val widgetOpacities: Map<Int, Int> = emptyMap(),
    /**
     * 마지막 조회에서 알게 된 대표회선의 entrId (v1.4.2). 통신사에서 대표회선을 바꿔 이 값과 다른 회선이
     * 대표가 되면, 새로고침할 때 화면도 새 대표회선으로 따라간다 (UsageSync)
     */
    val lastPrimaryKey: String? = null,
    /**
     * 사용자가 회선 목록을 끌어서 정한 순서 (v1.4.2). entrId 순서이며, 여기 없는 회선은 서버 순서대로 뒤에 붙는다.
     * 앱의 회선 선택 시트와 위젯 설정 화면이 이 순서를 따른다 (orderedLines)
     */
    val lineOrder: List<String> = emptyList(),
) {
    /** 지금 사용량을 보여 주는 회선 (고른 회선이 없으면 첫 번째) */
    val activeLine: UsageLine? get() = pickLine(lines, selectedEntrId)
}

// 파일 하나당 DataStore 인스턴스는 프로세스에 하나만 있어야 한다. 최상위 위임 프로퍼티로 만드는 게 표준 방식이다.
private val Context.usageDataStore: DataStore<Preferences> by preferencesDataStore(name = "usage")

/**
 * [UsageSync]가 쓰는 상태 저장소. 단위 시험에서 메모리 저장소로 바꿔 끼울 수 있게 인터페이스로 둔다 (v1.2.1).
 */
interface UsageStateStore {
    val state: Flow<UsageState>
    suspend fun update(transform: (UsageState) -> UsageState)
}

/** 사용량 상태를 DataStore에 JSON 한 덩어리로 저장한다. */
class UsageStore(context: Context) : UsageStateStore {

    private val dataStore = context.applicationContext.usageDataStore

    /** 값이 바뀔 때마다 새 상태를 내보내는 스트림. 구독하는 화면·위젯이 자동으로 다시 그려진다. */
    override val state: Flow<UsageState> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> decode(prefs[KEY]) }

    override suspend fun update(transform: (UsageState) -> UsageState) {
        dataStore.edit { prefs ->
            prefs[KEY] = UsageStateJson.encode(transform(decode(prefs[KEY])))
        }
    }

    // 저장된 JSON이 깨졌거나 형식이 바뀌었으면 처음 상태로 시작한다
    private fun decode(json: String?): UsageState =
        json?.let { runCatching { UsageStateJson.decode(it) }.getOrNull() } ?: UsageState()

    private companion object {
        val KEY = stringPreferencesKey("usage_state")
    }
}

/** 저장 형식 변환. 안드로이드에 의존하지 않게 분리해서 단위 테스트한다. */
object UsageStateJson {
    fun encode(state: UsageState): String = AldotJson.encodeToString(UsageState.serializer(), state)
    fun decode(json: String): UsageState = AldotJson.decodeFromString(UsageState.serializer(), json)
}
