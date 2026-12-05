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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.guest01.aldotwidget.AldotApp
import io.github.guest01.aldotwidget.AppContainer
import io.github.guest01.aldotwidget.MainActivity
import io.github.guest01.aldotwidget.R
import io.github.guest01.aldotwidget.data.ThemeColor
import io.github.guest01.aldotwidget.data.UsageLine
import io.github.guest01.aldotwidget.data.UsageState
import io.github.guest01.aldotwidget.data.defaultEntrIdForNewWidget
import io.github.guest01.aldotwidget.data.lineSnapshot
import io.github.guest01.aldotwidget.data.normalizeLineKey
import io.github.guest01.aldotwidget.data.pinnableLines
import io.github.guest01.aldotwidget.data.pinnedEntrId
import io.github.guest01.aldotwidget.data.snapshotEntrId
import io.github.guest01.aldotwidget.ui.main.LineOption
import io.github.guest01.aldotwidget.ui.main.MaxContentWidth
import io.github.guest01.aldotwidget.ui.settings.AppIcon
import io.github.guest01.aldotwidget.ui.settings.WideButton
import io.github.guest01.aldotwidget.ui.theme.AldotTheme
import io.github.guest01.aldotwidget.ui.theme.AldotWidgetTheme
import io.github.guest01.aldotwidget.work.RefreshWorker
import kotlinx.coroutines.launch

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
            AldotWidgetTheme(themeColor = settings?.themeColor ?: ThemeColor.DEFAULT) {
                val state by container.usageStore.state.collectAsStateWithLifecycle(initialValue = null)
                val scope = rememberCoroutineScope()
                val save: (String?) -> Unit = { entrId ->
                    scope.launch {
                        applySelection(container, appWidgetId, entrId)
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                        finish()
                    }
                }
                val openApp: () -> Unit = {
                    scope.launch {
                        // 앱을 열어 로그인하게 하더라도 위젯은 기본값(앱 선택 따라가기)으로 남겨 둔다
                        applySelection(container, appWidgetId, null)
                        startActivity(Intent(this@WidgetConfigActivity, MainActivity::class.java))
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                        finish()
                    }
                }
                WidgetConfigScreen(
                    state = state,
                    appWidgetId = appWidgetId,
                    isNewWidget = isNewWidget,
                    onSave = save,
                    onOpenApp = openApp,
                )
            }
        }
    }

    /** 고른 회선을 이 위젯에 저장하고 위젯을 다시 그린다. entrId가 null이면 "앱에서 고른 회선 따라가기" */
    private suspend fun applySelection(
        container: AppContainer,
        appWidgetId: Int,
        entrId: String?,
    ) {
        val normalized = normalizeLineKey(entrId)
        var needsRefresh = false
        container.usageStore.update { state ->
            val widgetLines = state.widgetLines.toMutableMap()
            if (normalized == null) widgetLines.remove(appWidgetId) else widgetLines[appWidgetId] = normalized
            // 이 회선의 사용량을 아직 받은 적이 없으면 바로 받아 오게 한다 (앱에서 고른 회선과 같은 회선이면 이미 있다)
            needsRefresh = normalized != null &&
                normalized != state.snapshotEntrId() &&
                state.lineSnapshot(normalized) == null
            state.copy(widgetLines = widgetLines)
        }
        // 이 회선의 사용량을 바로 받아 오게 한다. 걸어 둔 작업은 끝날 때 "갱신 중" 표시를 스스로 지우므로
        // (UsageSync.workerRefresh), 여기서 따로 상태를 건드리지 않아도 된다
        if (needsRefresh) RefreshWorker.enqueueNow(this)
        // 이 위젯만 다시 그린다 (다른 위젯은 자기 회선을 그대로 보여 주고 있다)
        runCatching {
            UsageWidget().update(this, GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId))
        }.onFailure { Log.w(TAG, "widget update failed", it) }
    }

    private companion object {
        const val TAG = "AldotWidget"
    }
}

/**
 * 회선 선택 화면. [state]가 아직 없으면(저장소를 읽는 중) 고리만 보여 준다.
 * 지금 지정된 회선은 처음 읽은 상태에서 한 번만 기억한다 (새로고침으로 상태가 바뀌어도 사용자가 누른 선택을 지우지 않는다).
 *
 * [isNewWidget]이면 아직 어느 위젯에도 지정하지 않은 회선을 미리 골라 둔다 (v1.2.1): 위젯을 이어서 놓을 때
 * 고르지 않고 저장해도 회선이 겹치지 않는다. 이미 놓인 위젯을 고쳐 열었을 때는 지정한 그대로(지정이 없으면 따라가기)로 둔다.
 */
@Composable
private fun WidgetConfigScreen(
    state: UsageState?,
    appWidgetId: Int,
    isNewWidget: Boolean,
    onSave: (String?) -> Unit,
    onOpenApp: () -> Unit,
) {
    val colors = AldotTheme.colors
    // 화면을 돌려도 고르던 값이 유지되게 한다
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var initialized by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (!initialized && state != null) {
            chosen = state.pinnedEntrId(appWidgetId)
                ?: if (isNewWidget) defaultEntrIdForNewWidget(state, appWidgetId) else null
            initialized = true
        }
    }
    val lines = state?.let { pinnableLines(it) }.orEmpty()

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
                        else -> Options(lines = lines, allLineCount = state.lines.size, chosen = chosen, onSelect = { chosen = it })
                    }
                }
            }
            Column(Modifier.widthIn(max = MaxContentWidth).fillMaxWidth()) {
                if (state != null && lines.isEmpty()) {
                    // 로그인 전: 위젯 배치를 막지 않으면서 앱에서 로그인하도록 안내한다
                    WideButton("앱에서 고른 회선 따라가기", primary = true, onClick = { onSave(null) })
                    Spacer(Modifier.height(8.dp))
                    WideButton("앱 열기", primary = false, onClick = onOpenApp)
                } else {
                    WideButton("저장", primary = true, enabled = state != null, onClick = { onSave(chosen) })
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
                "홈 화면의 위젯마다 다른 회선을 보여 줄 수 있어요",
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
) {
    val colors = AldotTheme.colors
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // 회선 목록을 먼저 두고, "앱에서 고른 회선 따라가기"는 목록 아래 선택지로 둔다 (v1.2.1)
        // (새 위젯은 목록의 한 회선이 미리 골라져 있어서 첫 줄이 실제 선택처럼 보이는 편이 낫다)
        SectionLabel("이 계정의 회선")
        lines.forEach { line ->
            LineOption(
                line = line,
                selected = line.entrId == chosen,
                onClick = { onSelect(line.entrId) },
            )
        }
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
