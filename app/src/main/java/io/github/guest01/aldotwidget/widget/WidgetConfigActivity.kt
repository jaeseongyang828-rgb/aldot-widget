package io.github.guest01.aldotwidget.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.guest01.aldotwidget.AldotApp
import io.github.guest01.aldotwidget.AppContainer
import io.github.guest01.aldotwidget.MainActivity
import io.github.guest01.aldotwidget.R
import io.github.guest01.aldotwidget.data.AccentColor
import io.github.guest01.aldotwidget.data.DEFAULT_WIDGET_OPACITY
import io.github.guest01.aldotwidget.data.ThemeColor
import io.github.guest01.aldotwidget.data.appAccent
import io.github.guest01.aldotwidget.data.colorLabel
import io.github.guest01.aldotwidget.data.toAccent
import io.github.guest01.aldotwidget.data.UsageLine
import io.github.guest01.aldotwidget.data.UsageState
import io.github.guest01.aldotwidget.data.WIDGET_OPACITY_RANGE
import io.github.guest01.aldotwidget.data.defaultEntrIdForNewWidget
import io.github.guest01.aldotwidget.data.lineSnapshot
import io.github.guest01.aldotwidget.data.normalizeLineKey
import io.github.guest01.aldotwidget.data.opacityAlpha
import io.github.guest01.aldotwidget.data.orderedLines
import io.github.guest01.aldotwidget.data.pinnableLines
import io.github.guest01.aldotwidget.data.pinnedEntrId
import io.github.guest01.aldotwidget.data.primaryLine
import io.github.guest01.aldotwidget.data.reorderedLineOrder
import io.github.guest01.aldotwidget.data.snapshotEntrId
import io.github.guest01.aldotwidget.data.widgetOpacity
import io.github.guest01.aldotwidget.ui.main.MaxContentWidth
import io.github.guest01.aldotwidget.ui.main.ReorderableLineList
import io.github.guest01.aldotwidget.ui.main.lineSubtitle
import io.github.guest01.aldotwidget.ui.main.lineTitle
import io.github.guest01.aldotwidget.ui.settings.AppIcon
import io.github.guest01.aldotwidget.ui.settings.WideButton
import io.github.guest01.aldotwidget.ui.theme.AldotTheme
import io.github.guest01.aldotwidget.ui.theme.AldotWidgetTheme
import io.github.guest01.aldotwidget.ui.theme.ThemeColorPicker
import io.github.guest01.aldotwidget.work.RefreshWorker
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 위젯 하나에 보여 줄 회선을 고르는 화면 (v1.2.0).
 *
 * 두 때에 열린다.
 * - 위젯을 홈 화면에 처음 놓을 때 (위젯 메타데이터의 android:configure). 시스템이 결과 코드를 보고 위젯을 남길지 정해서,
 *   "저장"을 누르면 RESULT_OK로 끝낸다
 * - 이미 놓인 위젯의 왼쪽 위 통신사 이름을 눌렀을 때 (Android 12+의 재설정, 그 아래 버전도 같은 화면)
 *
 * 앱에서 로그인하기 전이라 회선 목록이 비어 있어도 위젯 배치가 막히지 않게, "앱에서 고른 회선 따라가기"로 저장할 수 있게 한다.
 * 회선을 고르면 appWidgetId → entrId를 UsageState.widgetLines에 저장하고, 그 회선의 사용량을 아직 받은 적이 없으면
 * 백그라운드 갱신을 바로 걸어 위젯이 빈 화면으로 오래 있지 않게 한다.
 */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent
            ?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?.takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
            // 위젯의 이름 클릭으로 열 때는 PendingIntent가 거치는 경로(Glance 트램펄린)에서 extra가 빠질 수 있어
            // Intent의 주소에 적어 둔 위젯 번호도 본다 (configureAction 참고)
            ?: intent?.data?.lastPathSegment?.toIntOrNull()
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            // 위젯을 찾지 못하면 고를 것도 없다 (홈 화면이 아닌 곳에서 열린 경우)
            finish()
            return
        }
        // 위젯을 처음 놓을 때는 "저장"을 누른 뒤에만 RESULT_OK로 바꾼다 (뒤로 나가면 위젯이 놓이지 않는다)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        enableEdgeToEdge()

        // 홈 화면에 아직 놓이지 않은 위젯인지 (놓는 중에는 위젯 정보가 아직 없다). 새 위젯에만 기본 회선을 미리 골라 준다
        val isNewWidget = AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId) == null

        val container = (applicationContext as AldotApp).container
        setContent {
            val settings by container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = null)
            val appThemeColor = settings?.themeColor ?: ThemeColor.DEFAULT
            // 위젯 설정 화면 자체도 앱에서 고른 색(커스텀 색 포함)으로 그린다 (v1.4.1)
            AldotWidgetTheme(themeColor = appThemeColor, customColorArgb = settings?.customColorArgb) {
                val state by container.usageStore.state.collectAsStateWithLifecycle(initialValue = null)
                val scope = rememberCoroutineScope()
                val save: (ConfigSelection) -> Unit = { selection ->
                    scope.launch {
                        applySelection(container, appWidgetId, selection)
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                        finish()
                    }
                }
                val openApp: (ConfigSelection) -> Unit = { selection ->
                    scope.launch {
                        // 앱을 열어 로그인하게 하더라도 위젯은 기본값(앱 선택 따라가기)으로 남겨 둔다
                        applySelection(container, appWidgetId, selection.copy(entrId = null, refreshKeys = emptyList()))
                        startActivity(Intent(this@WidgetConfigActivity, MainActivity::class.java))
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                        finish()
                    }
                }
                WidgetConfigScreen(
                    state = state,
                    appWidgetId = appWidgetId,
                    isNewWidget = isNewWidget,
                    appAccent = settings?.appAccent() ?: appThemeColor.toAccent(),
                    appColorLabel = colorLabel(settings?.customColorArgb, appThemeColor.label),
                    onSave = save,
                    onOpenApp = openApp,
                    // '이 계정의 회선' 목록에서 끌어 바꾼 순서를 바로 저장한다 (v1.4.3)
                    onReorder = { order -> scope.launch { saveLineOrder(container, order) } },
                )
            }
        }
    }

    /**
     * 고른 회선과 `↻` 때 함께 새로고침할 회선들, 막대 색과 배경 불투명도를 이 위젯에 저장하고 위젯을 다시 그린다.
     * [ConfigSelection.entrId]가 null이면 "앱에서 고른 회선 따라가기"라서 새로고침 대상 지정도 함께 지운다 (v1.3.0).
     */
    private suspend fun applySelection(
        container: AppContainer,
        appWidgetId: Int,
        selection: ConfigSelection,
    ) {
        val normalized = normalizeLineKey(selection.entrId)
        // 표시 회선을 고르지 않았으면(따라가기) 새로고침 대상도 따로 두지 않는다
        val targets = if (normalized == null) emptySet() else selection.refreshKeys.mapNotNull(::normalizeLineKey).toSet()
        var needsRefresh = false
        var missingTargets: Set<String>? = null
        container.usageStore.update { state ->
            val widgetLines = state.widgetLines.toMutableMap()
            if (normalized == null) widgetLines.remove(appWidgetId) else widgetLines[appWidgetId] = normalized
            val widgetRefreshLines = state.widgetRefreshLines.toMutableMap()
            if (targets.isEmpty()) widgetRefreshLines.remove(appWidgetId)
            else widgetRefreshLines[appWidgetId] = targets
            // 이 회선의 사용량을 아직 받은 적이 없으면 바로 받아 오게 한다 (앱에서 고른 회선과 같은 회선이면 이미 있다)
            val shownKey = state.snapshotEntrId()
            val missing = targets.filter { it != shownKey && state.lineSnapshot(it) == null }
            val shownMissing = normalized != null && normalized != shownKey && state.lineSnapshot(normalized) == null
            needsRefresh = shownMissing || missing.isNotEmpty()
            // 체크한 회선이 있으면 그 회선들만 빨리 받는다. 표시 회선의 값이 아직 없으면 그것도 함께
            missingTargets = if (!needsRefresh) null
            else (targets + listOfNotNull(normalized.takeIf { shownMissing })).toSet().takeIf { it.isNotEmpty() }
            // 막대 색과 배경 불투명도 (v1.4.0, v1.4.1). 기본값(색 = 앱 테마 따라가기, 100%)이면 저장하지 않는다
            val widgetColors = state.widgetColors.toMutableMap()
            val widgetCustomColors = state.widgetCustomColors.toMutableMap()
            when {
                // 무지개 슬라이더로 고른 색. 옛 테마 색보다 먼저 쓰이므로 옛 값은 지운다
                selection.customColor != null -> {
                    widgetCustomColors[appWidgetId] = selection.customColor
                    widgetColors.remove(appWidgetId)
                }
                // 이번에 "앱 테마 따라가기"를 골랐으면 위젯에 남은 옛 색도 지운다
                selection.colorTouched -> {
                    widgetCustomColors.remove(appWidgetId)
                    widgetColors.remove(appWidgetId)
                }
                // 색을 건드리지 않았으면 v1.4.0에서 저장한 위젯 색을 그대로 둔다
            }
            val widgetOpacities = state.widgetOpacities.toMutableMap()
            if (selection.opacity >= DEFAULT_WIDGET_OPACITY) widgetOpacities.remove(appWidgetId)
            else widgetOpacities[appWidgetId] = selection.opacity.coerceIn(WIDGET_OPACITY_RANGE)
            state.copy(
                widgetLines = widgetLines,
                widgetRefreshLines = widgetRefreshLines,
                widgetColors = widgetColors,
                widgetCustomColors = widgetCustomColors,
                widgetOpacities = widgetOpacities,
            )
        }
        // 이 회선의 사용량을 바로 받아 오게 한다. 걸어 둔 작업은 끝날 때 "갱신 중" 표시를 스스로 지우므로
        // (UsageSync.workerRefresh), 여기서 따로 상태를 건드리지 않아도 된다
        if (needsRefresh) RefreshWorker.enqueueNow(this, missingTargets)
        // 이 위젯만 다시 그린다 (다른 위젯은 자기 회선을 그대로 보여 주고 있다)
        runCatching {
            UsageWidget().update(this, GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId))
        }.onFailure { Log.w(TAG, "widget update failed", it) }
    }

    /**
     * '이 계정의 회선' 목록에서 끌어 바꾼 순서를 [UsageState.lineOrder]에 바로 저장한다 (v1.4.3).
     * 저장하면 화면이 보고 있는 상태가 바뀌므로 `이 계정의 회선`과 함께 새로고침할 회선이 그 순서로 바로 다시 그려진다.
     * 번호를 읽지 못해 이 화면에 없는 회선의 자리는 건드리지 않는다 ([reorderedLineOrder]).
     * 저장에는 "저장" 버튼을 누를 필요가 없다(순서만 바꾸는 일이라 위젯 설정을 닫지 않아도 된다).
     */
    private suspend fun saveLineOrder(container: AppContainer, order: List<String>) {
        container.usageStore.update { state ->
            val keys = reorderedLineOrder(state, order)
            // 순서를 정할 수 없는 경우(회선 하나 등)에는 저장하던 값을 건드리지 않는다
            if (keys.size < 2 || keys == state.lineOrder) state else state.copy(lineOrder = keys)
        }
    }

    private companion object {
        const val TAG = "AldotWidget"
    }
}

/**
 * 위젯 설정 화면에서 고른 값들 (v1.4.0, v1.4.1). "저장"을 누를 때 한꺼번에 넘긴다.
 * [customColor]가 null이면 앱 테마 색을 따라가고, [opacity]가 100이면 완전 불투명(기본값)이다.
 * [colorTouched]는 이번에 색을 건드렸는지다: 건드리지 않았으면 v1.4.0에서 저장한 위젯 색을 그대로 둔다.
 */
internal data class ConfigSelection(
    val entrId: String?,
    val refreshKeys: List<String>,
    val customColor: Int?,
    val colorTouched: Boolean,
    val opacity: Int,
)

/**
 * 회선 선택 화면. [state]가 아직 없으면(저장소를 읽는 중) 고리만 보여 준다.
 * 지금 지정된 회선은 처음 읽은 상태에서 한 번만 기억한다 (새로고침으로 상태가 바뀌어도 사용자가 누른 선택을 지우지 않는다).
 *
 * [isNewWidget]이면 아직 어느 위젯에도 지정하지 않은 회선을 미리 골라 둔다 (v1.2.1): 위젯을 이어서 놓을 때
 * 고르지 않고 저장해도 회선이 겹치지 않는다. 이미 놓인 위젯을 고쳐 열었을 때는 지정한 그대로(지정이 없으면 따라가기)로 둔다.
 */
@Composable
internal fun WidgetConfigScreen(
    state: UsageState?,
    appWidgetId: Int,
    isNewWidget: Boolean,
    appAccent: AccentColor,
    appColorLabel: String,
    onSave: (ConfigSelection) -> Unit,
    onOpenApp: (ConfigSelection) -> Unit,
    /** 회선 목록의 손잡이(≡)를 끌어 바꾼 순서 (v1.4.3). 저장소의 lineOrder에 바로 쓴다 */
    onReorder: (List<String>) -> Unit = {},
) {
    val colors = AldotTheme.colors
    // 화면을 돌려도 고르던 값이 유지되게 한다
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    // `↻` 때 함께 새로고침할 회선들 (v1.3.0)
    var refreshKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // 이 위젯의 막대 색과 배경 불투명도 (v1.4.0, v1.4.1). customColor null = 앱 테마 따라가기
    var customColor by rememberSaveable { mutableStateOf<Int?>(null) }
    // 색을 이번에 건드렸는지. 건드리지 않았으면 v1.4.0의 위젯 색을 지우지 않는다
    var colorTouched by rememberSaveable { mutableStateOf(false) }
    // v1.4.0에서 이 위젯에 저장한 옛 팔레트 색 (있으면 지금 그 색으로 보이고 있다)
    var legacyColor by rememberSaveable { mutableStateOf<ThemeColor?>(null) }
    var opacity by rememberSaveable { mutableStateOf(DEFAULT_WIDGET_OPACITY) }
    var initialized by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (!initialized && state != null) {
            chosen = state.pinnedEntrId(appWidgetId)
                ?: if (isNewWidget) defaultEntrIdForNewWidget(state, appWidgetId) else null
            // 저장해 둔 체크가 있으면 그대로, 없으면 지금 표시할 회선 하나만 체크해 둔다
            val saved = state.widgetRefreshLines[appWidgetId].orEmpty()
                .mapNotNull(::normalizeLineKey)
                // 계정에서 사라진 회선은 체크 목록에도 남기지 않는다
                .filter { key -> state.lines.any { normalizeLineKey(it.entrId) == key } }
            refreshKeys = saved.takeIf { it.isNotEmpty() } ?: listOfNotNull(normalizeLineKey(chosen))
            customColor = state.widgetCustomColors[appWidgetId]
            legacyColor = state.widgetColors[appWidgetId]
            opacity = state.widgetOpacity(appWidgetId)
            initialized = true
        }
    }
    // 저장할 때 한꺼번에 넘길 값
    val selection = ConfigSelection(chosen, refreshKeys, customColor, colorTouched, opacity)
    val lines = state?.let { orderedLines(pinnableLines(it), it.lineOrder) }.orEmpty()

    Surface(color = colors.bg, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().weight(1f)) {
                Header()
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    when {
                        state == null -> Box(
                            Modifier.fillMaxWidth().height(120.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(Modifier.size(24.dp), color = colors.accent, strokeWidth = 2.5.dp)
                        }
                        lines.isEmpty() && state.lines.isEmpty() -> GuidanceCard()
                        else -> {
                            Options(
                                lines = lines,
                                allLineCount = state.lines.size,
                                // 대표회선은 서버가 준 순서(state.lines)에서 찾는다: 위 목록은 끌어 바꾼 순서다 (v1.4.5)
                                primaryEntrId = primaryLine(state.lines)?.entrId,
                                chosen = chosen,
                                onSelect = { entrId ->
                                    chosen = entrId
                                    // 표시할 회선을 바꾸면 그 회선도 새로고침 대상에 넣는다 (그 위젯이 보여 주는 값이다)
                                    val key = normalizeLineKey(entrId)
                                    if (key != null && key !in refreshKeys) refreshKeys = refreshKeys + key
                                },
                                onReorder = onReorder,
                            )
                            // 표시할 회선을 고른 뒤에만 `↻` 대상 회선을 고를 수 있다 (v1.3.0)
                            chosen?.let { shown ->
                                RefreshTargets(
                                    lines = lines,
                                    shown = shown,
                                    checked = refreshKeys,
                                    onToggle = { entrId, on ->
                                        refreshKeys = if (on) (refreshKeys + entrId).distinct() else refreshKeys - entrId
                                    },
                                )
                            }
                        }
                    }
                    // 막대 색과 배경 불투명도 (v1.4.0, v1.4.1). 회선·로그인과 상관없는 모양 설정이라 늘 보여 준다
                    if (state != null) {
                        Appearance(
                            appAccent = appAccent,
                            appColorLabel = appColorLabel,
                            customColor = customColor,
                            legacyColor = legacyColor,
                            onColor = { argb -> customColor = argb; colorTouched = true },
                            // "앱 테마 따라가기"를 고르면 v1.4.0의 위젯 색도 함께 지운다
                            onFollowApp = { customColor = null; legacyColor = null; colorTouched = true },
                            opacity = opacity,
                            onOpacity = { opacity = it },
                        )
                    }
                }
            }
            Column(Modifier.widthIn(max = MaxContentWidth).fillMaxWidth()) {
                if (state != null && lines.isEmpty()) {
                    // 로그인 전: 위젯 배치를 막지 않으면서 앱에서 로그인하도록 안내한다
                    WideButton("앱에서 고른 회선 따라가기", primary = true, onClick = { onSave(selection.copy(entrId = null, refreshKeys = emptyList())) })
                    Spacer(Modifier.height(8.dp))
                    WideButton("앱 열기", primary = false, onClick = { onOpenApp(selection) })
                } else {
                    WideButton("저장", primary = true, enabled = state != null, onClick = { onSave(selection) })
                }
                Text(
                    "위젯을 놓은 뒤에도 왼쪽 위 통신사 이름을 누르면 여기로 돌아와요",
                    fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun Header() {
    val colors = AldotTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIcon(size = 40.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Text("위젯에 표시할 회선", fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold, color = colors.text)
            Text(
                "홈 화면의 위젯마다 회선과 색을 다르게 고를 수 있어요",
                fontSize = 13.sp, lineHeight = 18.sp, color = colors.sub, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Options(
    lines: List<UsageLine>,
    allLineCount: Int,
    chosen: String?,
    onSelect: (String?) -> Unit,
    onReorder: (List<String>) -> Unit,
    /** 통신사 대표회선의 entrId. 그 줄에 `대표` 배지를 붙인다 (v1.4.5) */
    primaryEntrId: String? = null,
) {
    val colors = AldotTheme.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // 회선 목록을 먼저 두고, "앱에서 고른 회선 따라가기"는 목록 아래 선택지로 둔다 (v1.2.1)
        // (새 위젯은 목록의 한 회선이 미리 골라져 있어서 첫 줄이 실제 선택처럼 보이는 편이 낫다)
        SectionLabel("이 계정의 회선")
        // v1.4.3: 앱 설정·홈과 같은 손잡이(≡) 목록. 여기서 바꾼 순서는 바로 lineOrder에 저장되어
        // 홈과 설정의 회선 목록, 아래 '같이 새로고침할 회선'도 함께 그 순서로 바뀐다
        if (lines.size > 1) {
            Text(
                "오른쪽 손잡이(≡)를 위아래로 끌면 순서를 바꿀 수 있어요",
                fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
        }
        ReorderableLineList(
            lines = lines,
            selectedEntrId = chosen,
            onSelect = { entrId -> onSelect(entrId) },
            onReorder = onReorder,
            primaryEntrId = primaryEntrId,
        )
        if (allLineCount > lines.size) {
            Text(
                "번호를 읽지 못한 회선은 여기서 고를 수 없어요",
                fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
        }
        SectionLabel("또는")
        FollowAppOption(selected = chosen == null, onClick = { onSelect(null) })
    }
}

/**
 * `↻`를 누를 때 함께 새로고침할 회선을 고르는 체크박스 목록 (v1.3.0).
 *
 * 위젯의 새로고침 버튼이 다섯 회선을 모두 받으면 느리다. 그 위젯에서 보고 싶은 회선만 체크해 두면
 * 그 회선들만 빠르게 받아 온다. 지금 위젯이 보여 주는 회선에는 "표시 중"을 붙여 구분한다.
 */
@Composable
private fun RefreshTargets(
    lines: List<UsageLine>,
    shown: String,
    checked: List<String>,
    onToggle: (String, Boolean) -> Unit,
) {
    val colors = AldotTheme.colors
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionLabel("↻ 누를 때 같이 새로고침할 회선")
        Text(
            "위젯의 새로고침 버튼을 누르면 체크한 회선의 사용량을 함께 받아 와요",
            fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
        )
        lines.forEach { line ->
            val selected = line.entrId in checked
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) colors.stage else colors.bg)
                    .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle(line.entrId, it) })
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = selected,
                    // 줄 전체가 누를 수 있게 하고(위 toggleable), 체크 상자 자체는 보이기만 하게 한다
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(
                        checkedColor = colors.accent,
                        uncheckedColor = colors.muted,
                        checkmarkColor = colors.bg,
                    ),
                )
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(
                        lineTitle(line), fontSize = 15.sp, lineHeight = 20.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = lineSubtitle(line)
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle, fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (line.entrId.trim() == shown.trim()) {
                    Text("표시 중", fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                }
            }
        }
    }
}

/** "앱에서 고른 회선 따라가기" 줄. 앱 화면의 회선 선택 줄과 같은 모양으로 둔다 */
@Composable
private fun FollowAppOption(selected: Boolean, onClick: () -> Unit) {
    val colors = AldotTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.stage else colors.bg)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(colors.segment),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_phone), contentDescription = null, tint = colors.sub, modifier = Modifier.size(17.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                "앱에서 고른 회선 따라가기", fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "앱에서 회선을 바꾸면 이 위젯도 함께 바뀌어요",
                fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = "선택됨", tint = colors.accent, modifier = Modifier.size(20.dp))
        }
    }
}

/** 로그인 전 안내. 위젯을 놓는 일이 막히지 않게 이 화면에서 바로 "앱 선택 따라가기"로 저장할 수 있다 */
@Composable
private fun GuidanceCard() {
    val colors = AldotTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.stage)
            .padding(16.dp),
    ) {
        Text("아직 회선 정보가 없어요", fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = colors.text)
        Text(
            "먼저 앱에서 로그인한 뒤 위젯 왼쪽 위 이름을 눌러 회선을 고를 수 있어요",
            fontSize = 13.sp, lineHeight = 19.sp, color = colors.sub, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = AldotTheme.colors.muted,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
    )
}

/**
 * 막대 색과 배경 불투명도 (v1.4.0, v1.4.1).
 *
 * 회선과 상관없이 그 위젯의 모양만 바꾸는 설정이라, 회선을 고르지 않은 위젯(앱 회선 따라가기)에서도 보여 준다.
 * - 막대 색: "앱 테마 색 따라가기"(기본) 또는 빨·주·노·초·파·남·보·흰·검정 + 무지개 슬라이더
 * - 배경 불투명도: 슬라이더와 숫자 직접 입력, 0%(완전 투명)~100%(불투명)
 */
@Composable
private fun Appearance(
    appAccent: AccentColor,
    appColorLabel: String,
    customColor: Int?,
    legacyColor: ThemeColor?,
    onColor: (Int) -> Unit,
    onFollowApp: () -> Unit,
    opacity: Int,
    onOpacity: (Int) -> Unit,
) {
    val colors = AldotTheme.colors
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        SectionLabel("막대 색")
        // v1.4.0에서 고른 위젯 색이 남아 있으면 아직 앱 색을 따라가는 중이 아니다
        FollowThemeOption(selected = customColor == null && legacyColor == null, appAccent = appAccent, onClick = onFollowApp)
        ThemeColorPicker(
            selectedArgb = customColor,
            onSelect = onColor,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )
        Text(
            when {
                customColor != null -> "${colorLabel(customColor, "")}으로 보여 줘요"
                // v1.4.0에서 이 위젯에 고른 색이 남아 있을 때. 색을 누르면 새 색으로 바뀐다
                legacyColor != null -> "이전 버전에서 고른 ${legacyColor.label}으로 보여 주고 있어요. 색을 누르면 바뀌어요"
                else -> "앱 테마 색($appColorLabel)을 따라가요"
            },
            fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp),
        )

        SectionLabel("배경 불투명도")
        Text(
            "위젯 카드 바탕을 투명하게 만들어요. 낮추면 홈 화면 배경이 비쳐요",
            fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        OpacityPreview(customColor = customColor, legacyColor = legacyColor, appAccent = appAccent, opacity = opacity)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = opacity.toFloat(),
                onValueChange = { onOpacity(it.roundToInt().coerceIn(WIDGET_OPACITY_RANGE)) },
                valueRange = WIDGET_OPACITY_RANGE.first.toFloat()..WIDGET_OPACITY_RANGE.last.toFloat(),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            OpacityField(opacity = opacity, onOpacity = onOpacity)
        }
    }
}

/** "앱 테마 색 따라가기" 줄. 회선의 "앱에서 고른 회선 따라가기"와 같은 모양으로 둔다 */
@Composable
private fun FollowThemeOption(selected: Boolean, appAccent: AccentColor, onClick: () -> Unit) {
    val colors = AldotTheme.colors
    val swatch = Color(if (colors.isDark) appAccent.night else appAccent.day)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.stage else colors.bg)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(colors.segment),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(16.dp).clip(CircleShape).background(swatch))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                "앱 테마 색 따라가기", fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "앱에서 테마 색을 바꾸면 이 위젯도 함께 바뀌어요",
                fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = "선택됨", tint = colors.accent, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * 배경 불투명도를 눈으로 확인하는 작은 미리보기.
 * 카드 바탕을 같은 불투명도로 덮어, 낮출수록 뒤의 회색 띠가 비치는 것을 바로 알 수 있게 한다.
 */
@Composable
private fun OpacityPreview(customColor: Int?, legacyColor: ThemeColor?, appAccent: AccentColor, opacity: Int) {
    val colors = AldotTheme.colors
    // 미리보기 막대는 지금 고른 색(또는 앱 색)을 그대로 보여 준다
    val accent = when {
        customColor != null -> Color(customColor)
        legacyColor != null -> Color(if (colors.isDark) legacyColor.night else legacyColor.day)
        else -> Color(if (colors.isDark) appAccent.night else appAccent.day)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.segment)
            .padding(10.dp),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.bg.copy(alpha = opacityAlpha(opacity)))
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("데이터 남음", fontSize = 11.sp, lineHeight = 15.sp, color = colors.sub, maxLines = 1)
            Text("5.2 GB", fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = colors.text, maxLines = 1)
            Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(colors.line)) {
                Box(Modifier.fillMaxWidth(0.62f).fillMaxHeight().clip(CircleShape).background(accent))
            }
        }
    }
}

/** 불투명도를 숫자로 직접 입력하는 칸 (0~100). 슬라이더와 같은 값을 본다 */
@Composable
private fun OpacityField(opacity: Int, onOpacity: (Int) -> Unit) {
    val colors = AldotTheme.colors
    // 직접 치는 동안에는 친 글자를 그대로 보여 주고, 슬라이더로 값이 바뀌면 칸도 따라간다
    var text by rememberSaveable { mutableStateOf(opacity.toString()) }
    LaunchedEffect(opacity) {
        if (text.isNotEmpty() && text.toIntOrNull() != opacity) text = opacity.toString()
    }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val digits = raw.filter { it.isDigit() }.take(3)
            text = digits
            // 빈 칸은 0%로 본다 (지우고 다시 치는 동안 슬라이더가 따라온다)
            onOpacity(digits.toIntOrNull()?.coerceIn(WIDGET_OPACITY_RANGE) ?: WIDGET_OPACITY_RANGE.first)
        },
        modifier = Modifier.width(94.dp),
        singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(
            fontSize = 15.sp, textAlign = TextAlign.Center, color = colors.text,
        ),
        suffix = { Text("%", fontSize = 13.sp, color = colors.sub) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}
