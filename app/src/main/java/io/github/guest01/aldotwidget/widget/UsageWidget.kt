package io.github.guest01.aldotwidget.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity as actionStartActivityIntent
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import io.github.guest01.aldotwidget.AldotApp
import io.github.guest01.aldotwidget.MainActivity
import io.github.guest01.aldotwidget.R
import io.github.guest01.aldotwidget.WidgetOpen
import io.github.guest01.aldotwidget.data.Quota
import io.github.guest01.aldotwidget.data.DEFAULT_WIDGET_OPACITY
import io.github.guest01.aldotwidget.data.SyncStatus
import io.github.guest01.aldotwidget.data.ThemeColor
import io.github.guest01.aldotwidget.data.opacityAlpha
import io.github.guest01.aldotwidget.data.UsageFormat
import io.github.guest01.aldotwidget.data.UsageSnapshot
import io.github.guest01.aldotwidget.data.UsageState
import io.github.guest01.aldotwidget.data.WidgetLineInfo
import io.github.guest01.aldotwidget.data.isWidgetRefreshing
import io.github.guest01.aldotwidget.data.pinnedEntrId
import io.github.guest01.aldotwidget.data.sampleSnapshot
import io.github.guest01.aldotwidget.data.snapshotForWidget
import io.github.guest01.aldotwidget.data.widgetLineInfo
import io.github.guest01.aldotwidget.data.widgetPhone
import io.github.guest01.aldotwidget.data.widgetAccent
import io.github.guest01.aldotwidget.data.appAccent
import io.github.guest01.aldotwidget.data.toAccent
import io.github.guest01.aldotwidget.data.widgetOpacity
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * 홈 화면 위젯. Compose와 비슷하게 쓰지만, 실제로는 RemoteViews로 바뀌어 런처가 그린다.
 * 그래서 androidx.compose.material3 컴포넌트가 아니라 androidx.glance.* 컴포넌트만 쓸 수 있다.
 */
class UsageWidget : GlanceAppWidget() {

    // 런처가 알려 주는 실제 크기로 그린다. 고리 크기와 막대 길이를 위젯 크기에 맞춰 계산하기 때문이다.
    override val sizeMode = SizeMode.Exact

    // 위젯 목록 미리보기는 실제 크기를 모르므로 여러 크기로 미리 그려 둔다.
    // 런처는 미리보기 칸에 들어가는 것 중 가장 큰 것을 고른다 (칸보다 크면 못 고르고 더 작은 모양이 나온다).
    override val previewSizeMode = SizeMode.Responsive(PREVIEW_SIZES)

    /** Android 15+ 위젯 목록에 보일 미리보기. 실제 위젯과 같은 코드로 가짜 데이터를 그린다. */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent {
            UsageWidgetContent(UsageState(snapshot = sampleSnapshot(), status = SyncStatus.OK))
        }
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // 런처가 알려 준 실제 크기 (레이아웃 기준값을 정할 때 참고). adb logcat -s AldotWidget
        Log.d(TAG, "sizes=${GlanceAppWidgetManager(context).getAppWidgetSizes(id)}")
        // 이 위젯의 appWidgetId. 위젯마다 지정한 회선(widgetLines)을 찾는 키다.
        // 미리보기처럼 등록되지 않은 GlanceId면 예외가 나므로, 그때는 앱에서 고른 회선을 그린다
        val appWidgetId = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrNull()
        val container = (context.applicationContext as AldotApp).container
        // 처음 그릴 때부터 고른 색이 나오도록 설정을 먼저 읽어 둔다
        val initialSettings = container.settingsStore.current()
        provideContent {
            val state by container.usageStore.state.collectAsState(initial = null)
            val settings by container.settingsStore.settings.collectAsState(initial = initialSettings)
            // 이 위젯의 커스텀 색 → 위젯 테마 색 → 앱 커스텀 색 → 앱 테마 색 (v1.4.1)
            val accent = state?.widgetAccent(appWidgetId, settings) ?: settings.appAccent()
            // 이 위젯의 배경 불투명도 (v1.4.0). 기본 100% = 완전 불투명
            val opacity = state?.widgetOpacity(appWidgetId) ?: DEFAULT_WIDGET_OPACITY
            CompositionLocalProvider(
                LocalAccent provides accentOf(accent),
                LocalCardColor provides cardColor(opacity),
            ) {
                UsageWidgetContent(state, appWidgetId)
            }
        }
    }

    companion object {
        private const val TAG = "AldotWidget"

        // 1칸은 고리만 있어서 한 크기면 되고, 2칸은 막대 길이가 폭을 따르므로 폭을 몇 단계로 나눈다
        private val PREVIEW_SIZES = buildSet {
            add(DpSize(80.dp, 80.dp))
            for (width in listOf(140, 170, 200, 230)) {
                add(DpSize(width.dp, 80.dp))
                add(DpSize(width.dp, 180.dp))
            }
        }
    }
}

/**
 * 시안의 고정 색. 폰이 다크 모드면 night 색을 쓴다 (런처가 알아서 바꿔 끼운다).
 * 강조색은 사용자가 고른 테마 색(LocalAccent)이고, 다크 모드에서는 같은 계열의 밝은 색이다.
 */
private object WidgetColors {
    val card = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF1F242C))
    val text = ColorProvider(day = Color(0xFF191F28), night = Color(0xFFF2F4F6))
    val sub = ColorProvider(day = Color(0xFF4E5968), night = Color(0xFFB0B8C1))
    val track = ColorProvider(day = Color(0xFFE5E8EB), night = Color(0xFF3A414B))
    val error = ColorProvider(day = Color(0xFFB42318), night = Color(0xFFFF8A80))
}

/** 사용자가 고른 색(설정). 위젯 전체에 내려보낸다. */
private val LocalAccent = staticCompositionLocalOf { accentOf(ThemeColor.DEFAULT.toAccent()) }

/**
 * 위젯 카드 바탕색. 위젯마다 지정한 배경 불투명도(v1.4.0)에 따라 알파만 바꾼다.
 * RGB는 그대로 두어(밝은 화면 흰색, 어두운 화면 짙은 회색) 반투명해도 글자가 읽힌다.
 */
private val LocalCardColor = staticCompositionLocalOf { WidgetColors.card }

/**
 * 고른 색 → 위젯 색. 커스텀 색은 day/night가 같아서 폰이 다크 모드여도 사용자가 고른 그 색으로 그린다
 * (흰색 #FFFFFFFF, 검정 #FF181B20도 그대로).
 */
private fun accentOf(accent: io.github.guest01.aldotwidget.data.AccentColor) =
    ColorProvider(day = Color(accent.day), night = Color(accent.night))

/** 카드 바탕색에 불투명도(0..100)를 적용한 색. 100%면 WidgetColors.card와 같다 */
private fun cardColor(percent: Int): androidx.glance.unit.ColorProvider {
    val alpha = opacityAlpha(percent)
    return ColorProvider(
        day = Color(0xFFFFFFFF).copy(alpha = alpha),
        night = Color(0xFF1F242C).copy(alpha = alpha),
    )
}

/** 아래쪽 상태 줄에 필요한 값 */
private class WidgetStatus(val failed: Boolean, val refreshing: Boolean, val long: String, val short: String)

@Composable
private fun UsageWidgetContent(state: UsageState?, appWidgetId: Int? = null) {
    val size = LocalSize.current
    val layout = WidgetLayout.of(size)
    val tiny = layout == WidgetLayout.TINY
    val context = LocalContext.current
    // 이 위젯에 지정된 회선(v1.2.0). null이면 앱에서 고른 회선을 따른다
    val lineInfo = state?.widgetLineInfo(appWidgetId)
    val snapshot = state?.snapshotForWidget(appWidgetId)
    // 이 위젯이 보여 주는 회선의 마스킹 번호 (v1.3.2). 같은 통신사의 회선을 구분하는 데 쓴다
    val phone = state?.widgetPhone(appWidgetId)
    // 위젯 왼쪽 위 이름을 누르면 회선 선택 화면을 연다 (그 위젯의 appWidgetId를 함께 넘긴다)
    val configAction = appWidgetId?.let { configureAction(context, it) }
    // 위젯 본문을 누르면 앱이 열린다. 이 위젯에 지정된 회선을 함께 넘겨 앱이 그 회선을 바로 보여 준다 (v1.2.2)
    val openApp = openAppAction(context, appWidgetId, state?.pinnedEntrId(appWidgetId))
    // 이 위젯의 ↻는 그 위젯에서 체크한 회선만 받는다 (v1.3.0). 그래서 위젯 번호를 함께 보낸다
    val refresh = refreshAction(appWidgetId)

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(LocalCardColor.current)
            .launcherCorner()
            .clickable(openApp),
    ) {
        when {
            // 위젯 글자는 줄바꿈 규칙을 정할 수 없어서 1×1에서는 한 줄에 들어가는 짧은 문구를 쓴다
            state == null -> Message(tiny, if (tiny) "불러오는 중" else "불러오는 중…")
            state.status == SyncStatus.NEED_LOGIN ->
                if (tiny) Message(true, "로그인 필요", "눌러서 열기") else Message(false, "로그인이 필요해요", "눌러서 앱 열기")
            // 회선을 지정했는데 그 회선의 사용량을 아직 받은 적이 없다 (방금 지정했거나 첫 갱신 전)
            lineInfo != null && snapshot == null -> {
                PinnedPending(lineInfo, layout, configAction, refresh)
                if (!tiny) CornerRefresh(state.isWidgetRefreshing(appWidgetId, System.currentTimeMillis()), refresh)
            }
            snapshot == null && state.status == SyncStatus.ERROR ->
                if (tiny) Message(true, "갱신 실패", "눌러서 열기") else Message(false, "불러오지 못했어요", "눌러서 앱 열기")
            snapshot == null -> {
                val appName = LocalContext.current.getString(R.string.app_name)
                if (tiny) Message(true, appName, "눌러서 시작") else Message(false, appName, "눌러서 로그인")
            }
            else -> {
                val status = statusOf(snapshot, state, appWidgetId)
                // 지정된 회선이 있는 위젯은 첫 줄에 그 회선 이름을 보여 준다 (위젯이 둘일 때 어느 회선인지 구분된다)
                val lineName = if (lineInfo != null) snapshot.partnerName ?: lineInfo.name else null
                when (layout) {
                    WidgetLayout.TINY -> Tiny(snapshot, status, size, refresh)
                    WidgetLayout.COMPACT -> Compact(snapshot, status, size, lineName, configAction, phone)
                    WidgetLayout.SQUARE -> Square(snapshot, status, size, lineName, configAction, phone)
                    WidgetLayout.WIDE -> Wide(snapshot, status, size, lineName, configAction, phone)
                }
                // 1×1은 아래 시각 줄이 새로고침 버튼이다
                if (!tiny) CornerRefresh(status.refreshing, refresh)
            }
        }
    }
}

/**
 * 위젯 하나에 지정된 회선이 아직 사용량을 받기 전일 때의 화면.
 * 그 회선의 이름과 번호를 보여 주고, 새로고침하면 받아 온다는 것을 알린다 (이름을 누르면 회선을 바꾸는 화면이 열린다).
 */
@Composable
private fun PinnedPending(info: WidgetLineInfo, layout: WidgetLayout, configAction: Action?, refresh: Action) {
    when (layout) {
        WidgetLayout.TINY ->
            // 1×1은 좁아서 두 줄만 넣고, 누르면 새로고침한다 (아래 시각 줄 대신 전체가 버튼)
            Column(
                GlanceModifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp)
                    .clickable(refresh),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(info.name, style = valueStyle(11).copy(textAlign = TextAlign.Center), maxLines = 1)
                Text("눌러서 불러오기", style = subStyle(9).copy(textAlign = TextAlign.Center), maxLines = 1)
            }
        // 2×1은 높이가 낮아 이름과 한 줄 안내만 (번호까지 넣으면 잘린다)
        WidgetLayout.COMPACT -> Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            NameLine(info.name, configAction, 11)
            Spacer(GlanceModifier.defaultWeight())
            Text("새로고침하면 불러와요", style = subStyle(11), maxLines = 1)
        }
        else -> Column(GlanceModifier.fillMaxSize().padding(CONTENT_PADDING)) {
            NameLine(info.name, configAction, 12)
            info.detail?.let {
                Spacer(GlanceModifier.height(2.dp))
                Text(it, style = subStyle(11), maxLines = 1)
            }
            Spacer(GlanceModifier.defaultWeight())
            Text("새로고침하면 사용량을 불러와요", style = subStyle(12), maxLines = 2)
            Spacer(GlanceModifier.height(2.dp))
            Text("오른쪽 위 새로고침을 눌러 주세요", style = subStyle(10), maxLines = 1)
        }
    }
}

/** 위젯 왼쪽 위 회선(통신사) 이름. 누르면 그 위젯의 회선을 바꾸는 화면이 열린다 */
@Composable
private fun NameLine(name: String, configAction: Action?, sizeSp: Int = 11) {
    Text(
        name,
        style = subStyle(sizeSp),
        maxLines = 1,
        modifier = if (configAction != null) GlanceModifier.clickable(configAction) else GlanceModifier,
    )
}

/**
 * 이 위젯의 ↻ 동작. 위젯 번호를 함께 넘겨, 그 위젯에서 체크한 회선만 받게 한다 (v1.3.0).
 * 번호를 모르는 미리보기에서는 예전처럼 전체를 받는 버튼을 둔다.
 */
private fun refreshAction(appWidgetId: Int?): Action =
    if (appWidgetId == null) actionRunCallback<RefreshAction>()
    else actionRunCallback<RefreshAction>(actionParametersOf(APP_WIDGET_ID to appWidgetId))

/**
 * 위젯 본문(통신사 이름·새로고침 버튼을 뺀 나머지)을 눌러 앱을 열 때, 이 위젯에 지정된 회선을 함께 넘긴다 (v1.2.2).
 * 위젯마다 data URI가 달라야 PendingIntent가 서로 덮어쓰지 않는다.
 */
private fun openAppAction(context: Context, appWidgetId: Int?, entrId: String?): Action {
    val intent = Intent(context, MainActivity::class.java).setData(WidgetOpen.uri(entrId, appWidgetId))
    entrId?.let { intent.putExtra(WidgetOpen.EXTRA_ENTR_ID, it) }
    return actionStartActivityIntent(intent)
}

/** 위젯이 열릴 때 그 위젯의 appWidgetId를 함께 넘겨 회선 선택 화면을 연다 */
private fun configureAction(context: Context, appWidgetId: Int): Action =
    actionStartActivityIntent(
        Intent(context, WidgetConfigActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            // 위젯마다 다른 PendingIntent가 되게 (같은 위젯이면 늘 같은 동작이다)
            .setData(Uri.parse("aldotwidget://widget-configure/$appWidgetId")),
        actionParametersOf(APP_WIDGET_ID to appWidgetId),
    )

private fun statusOf(snapshot: UsageSnapshot, state: UsageState, appWidgetId: Int?): WidgetStatus {
    val now = Instant.now()
    val zone = ZoneId.systemDefault()
    val failed = state.status == SyncStatus.ERROR
    // 이 위젯에서 체크하지 않은 회선을 받는 중이면 이 위젯은 "갱신 중"이 아니다 (v1.3.0)
    val refreshing = state.isWidgetRefreshing(appWidgetId, now.toEpochMilli())
    return WidgetStatus(
        failed = failed,
        refreshing = refreshing,
        long = WidgetText.long(snapshot.fetchedAt, failed, refreshing, now, zone),
        short = WidgetText.short(snapshot.fetchedAt, failed, refreshing, now, zone),
    )
}

/** 1×1: 가운데 고리 안에 남은 용량, 아래 시각 줄을 누르면 새로고침 */
@Composable
private fun Tiny(snapshot: UsageSnapshot, status: WidgetStatus, size: DpSize, refresh: Action) {
    Column(
        modifier = GlanceModifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val data = snapshot.data
        // 1칸 크기는 기기마다 크게 다르다 (Pixel ≈82dp, Fold8 커버 ≈113dp). 남는 높이에 맞춰 고리를 키우고,
        // 작은 고리에서는 글자와 선을 줄여 숫자가 고리에 겹치지 않게 한다.
        val ringSize = minOf(60.dp, size.height - 12.dp - TINY_STATUS_HEIGHT, size.width - 16.dp)
        val small = ringSize < 56.dp
        Ring(ratio = data?.remainingRatio ?: 0f, size = ringSize, stroke = if (small) 5.dp else 6.dp) {
            // 무제한이면 숫자 대신 "무제한" (1×1 고리 안에도 세 글자는 들어간다)
            val (number, unit) = WidgetText.splitUnit(data?.let { UsageFormat.remaining(it, UsageFormat::dataKb) } ?: "-")
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(number, style = valueStyle(if (small) 12 else 14), maxLines = 1)
                if (unit.isNotEmpty()) Text(unit, style = subStyle(if (small) 8 else 9), maxLines = 1)
            }
        }
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(TINY_STATUS_HEIGHT)
                .clickable(refresh),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusIcon(status, 11.dp)
            Spacer(GlanceModifier.width(3.dp))
            Text(status.short, style = statusStyle(status), maxLines = 1)
        }
    }
}

private val TINY_STATUS_HEIGHT = 20.dp

/** 2×1: 왼쪽 고리(남은 %), 오른쪽 남은 용량과 상태 */
@Composable
private fun Compact(
    snapshot: UsageSnapshot,
    status: WidgetStatus,
    size: DpSize,
    lineName: String?,
    configAction: Action?,
    phone: String?,
) {
    Row(
        modifier = GlanceModifier.fillMaxSize().padding(CONTENT_PADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val data = snapshot.data
        val ratio = data?.remainingRatio ?: 0f
        Ring(ratio = ratio, size = minOf(64.dp, size.height - CONTENT_PADDING * 2), stroke = 7.dp) {
            val unlimited = data?.unlimited == true
            Text(
                if (unlimited) UsageFormat.UNLIMITED else "${(ratio * 100).roundToInt()}%",
                style = valueStyle(if (unlimited) 11 else 13),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.width(12.dp))
        Column {
            // 회선을 지정한 위젯은 "데이터 남음" 대신 그 회선 이름을 보여 준다 (두 위젯을 구분하고, 누르면 회선을 바꾼다)
            if (lineName != null) NameLine(lineName, configAction, 11) else Text("데이터 남음", style = subStyle(11))
            if (data == null) {
                Text("정보 없음", style = valueStyle(20), maxLines = 1)
            } else if (data.unlimited) {
                Text(UsageFormat.UNLIMITED, style = valueStyle(20), maxLines = 1)
            } else {
                // 좁은 폰의 2칸(≈179dp)에서는 고리 옆 글자 자리가 70dp 남짓이라 "100.7 GB"를 한 크기로 쓰면 "100.7 …"로 잘린다.
                // 그래서 단위는 작게 따로 쓰고, 숫자가 다섯 글자 이상(100.7)이면 숫자도 한 단계 줄인다.
                val (number, unit) = WidgetText.splitUnit(UsageFormat.dataKb(data.remaining))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(number, style = valueStyle(if (number.length >= 5) 18 else 20), maxLines = 1)
                    Text(" $unit", style = valueStyle(13), maxLines = 1, modifier = GlanceModifier.padding(bottom = 2.dp))
                }
            }
            // 2×1은 높이가 100dp 남짓이고 고리 옆 글자 자리가 70dp 남짓이라 한 줄만 더 넣을 수 있다.
            // 같은 통신사의 회선을 구분하는 번호를 먼저 보여 주고(v1.3.2), 번호를 모를 때만 쓴 양을 보여 준다.
            // 높이가 모자라는 미리보기(80dp)에서는 두 줄 다 넣지 않는다
            when {
                phone != null && size.height >= COMPACT_USED_HEIGHT -> Text(phone, style = subStyle(PHONE_SIZE_NARROW), maxLines = 1)
                phone == null && data != null && size.height >= COMPACT_USED_HEIGHT ->
                    Text("사용 ${UsageFormat.dataKb(data.used)}", style = subStyle(10), maxLines = 1)
            }
            StatusLine(status)
        }
    }
}

/** 쓴 양을 한 줄 더 넣을 수 있는 2×1 높이. 1줄 위젯(≈101dp)은 되고 미리보기 80dp는 안 된다 */
private val COMPACT_USED_HEIGHT = 96.dp

/** 2×2: 데이터 크게 + 막대(쓴 양·전체량), 음성·문자(부가통화가 있으면 한 줄 더), 맨 아래 상태 */
@Composable
private fun Square(
    snapshot: UsageSnapshot,
    status: WidgetStatus,
    size: DpSize,
    lineName: String?,
    configAction: Action?,
    phone: String?,
) {
    // Glance는 Row·Column·Box 하나에 자식을 10개까지만 그리고 나머지는 버린다.
    // 그래서 데이터 / 음성·문자 / 상태를 묶음으로 나눈다 (한 Column에 다 넣었을 때 맨 아래 상태 줄이 사라졌다).
    Column(GlanceModifier.fillMaxSize().padding(CONTENT_PADDING)) {
        Column(GlanceModifier.fillMaxWidth()) {
            val data = snapshot.data
            // 첫 줄은 오른쪽 위 새로고침 아이콘과 높이를 맞춘다.
            // 낮은 2×2(200dp 미만)에서 글자를 키우면 맨 아래 상태 줄이 잘려서, 그때는 통신사 이름 줄을 뺀다.
            // (부가통화 줄이 있으면 한 줄이 더 늘어나서 통신사 이름은 조금 더 높은 크기에서만 넣는다)
            val showName = size.height >= 200.dp && (snapshot.voiceAddon == null || size.height >= 210.dp)
            if (showName) {
                Box(GlanceModifier.height(20.dp), contentAlignment = Alignment.CenterStart) {
                    NameLine(lineName ?: snapshot.partnerName ?: "알닷", configAction)
                }
                Spacer(GlanceModifier.height(6.dp))
                // "데이터 남음" 줄 오른쪽 끝에 그 회선의 번호를 함께 쓴다 (v1.3.2).
                // 이 줄은 오른쪽 위 새로고침 아이콘 아래라 번호가 아이콘과 겹치지 않는다
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("데이터 남음", style = subStyle(11), maxLines = 1, modifier = GlanceModifier.defaultWeight())
                    if (phone != null) Text(phone, style = subStyle(PHONE_SIZE), maxLines = 1)
                }
            } else {
                // 낮은 2×2: 통신사 이름 줄 없이 이 줄에 이름과 번호를 함께 넣는다.
                // 오른쪽 위 새로고침 아이콘 자리(약 40dp)는 비워 두고, 자리가 모자라면 이름 쪽이 줄어든다
                Box(
                    GlanceModifier.height(20.dp).fillMaxWidth().padding(end = CORNER_REFRESH_WIDTH),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (lineName != null) {
                            Text(
                                lineName, style = subStyle(11), maxLines = 1,
                                modifier = (if (configAction != null) GlanceModifier.clickable(configAction) else GlanceModifier)
                                    .defaultWeight(),
                            )
                        } else {
                            Text("데이터 남음", style = subStyle(11), maxLines = 1, modifier = GlanceModifier.defaultWeight())
                        }
                        if (phone != null) {
                            Spacer(GlanceModifier.width(4.dp))
                            Text(phone, style = subStyle(PHONE_SIZE_NARROW), maxLines = 1)
                        }
                    }
                }
            }
            if (data == null) {
                Text("정보 없음", style = valueStyle(24), maxLines = 1)
            } else if (data.unlimited) {
                Text(UsageFormat.UNLIMITED, style = valueStyle(24), maxLines = 1)
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(UsageFormat.dataKb(data.remaining), style = valueStyle(24), maxLines = 1)
                    Text(" 남음", style = subStyle(11), maxLines = 1, modifier = GlanceModifier.padding(bottom = 3.dp))
                }
            }
            if (data != null) {
                // 남은 양만 보면 오해하기 쉬워서 쓴 양(과 전체량)을 한 줄 더 쓴다
                Text(
                    if (data.unlimited) "사용 ${UsageFormat.dataKb(data.used)}"
                    else "사용 ${UsageFormat.dataKb(data.used)} · 전체 ${UsageFormat.dataKb(data.total)}",
                    style = subStyle(11), maxLines = 1,
                )
                Spacer(GlanceModifier.height(4.dp))
                Bar(data.remainingRatio, width = size.width - CONTENT_PADDING * 2)
            }
        }
        Column(GlanceModifier.fillMaxWidth().padding(top = 8.dp)) {
            SmallQuotaLine("음성", snapshot.voice, UsageFormat::voiceMinutes)
            Spacer(GlanceModifier.height(3.dp))
            SmallQuotaLine("문자", snapshot.sms, UsageFormat::smsCount)
            if (snapshot.voiceAddon != null) {
                Spacer(GlanceModifier.height(3.dp))
                SmallQuotaLine("부가통화", snapshot.voiceAddon, UsageFormat::voiceMinutes, labelSize = 11)
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        StatusLine(status)
    }
}

/** 2×2를 넓혔을 때: 위에 이름과 상태, 아래에 막대 세 줄 */
@Composable
private fun Wide(
    snapshot: UsageSnapshot,
    status: WidgetStatus,
    size: DpSize,
    lineName: String?,
    configAction: Action?,
    phone: String?,
) {
    Column(GlanceModifier.fillMaxSize().padding(CONTENT_PADDING)) {
        Row(GlanceModifier.height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            NameLine(lineName ?: snapshot.partnerName ?: "알닷", configAction, 12)
            Spacer(GlanceModifier.width(8.dp))
            StatusLine(status)
        }
        // 같은 통신사의 회선을 구분하도록 번호를 이름 아래 한 줄로 쓴다 (v1.3.2).
        // 이름·시각과 같은 줄에 넣으면 폭이 모자라 위젯이 좁을 때 아이콘 쪽으로 밀리므로 아래 줄에 둔다
        if (phone != null) {
            Spacer(GlanceModifier.height(2.dp))
            Text(phone, style = subStyle(PHONE_SIZE), maxLines = 1)
        }
        // 남는 높이는 가운데에 두어 막대들이 아래 여백(16dp)에 붙게 한다
        Spacer(GlanceModifier.defaultWeight())
        val barWidth = size.width - CONTENT_PADDING * 2
        QuotaRow("데이터", snapshot.data, UsageFormat::dataKb, barWidth)
        Spacer(GlanceModifier.height(14.dp))
        QuotaRow("음성", snapshot.voice, UsageFormat::voiceMinutes, barWidth)
        Spacer(GlanceModifier.height(14.dp))
        QuotaRow("문자", snapshot.sms, UsageFormat::smsCount, barWidth)
    }
}

private val CONTENT_PADDING = 16.dp

/**
 * 위젯 위쪽에 통신사 이름과 함께 쓰는 마스킹 번호의 글자 크기 (v1.3.2).
 * 통신사 이름(11~12sp)보다 작게 써서 이름과 섞이지 않게 하고, 좁은 2×1·2×2에서는 한 단계 더 줄인다.
 */
private const val PHONE_SIZE = 10
private const val PHONE_SIZE_NARROW = 9

/** 오른쪽 위 새로고침 아이콘(40dp 버튼을 5dp 안쪽에)이 차지하는 폭. 맨 위 줄 글자가 그 밑으로 들어가지 않게 비운다 */
private val CORNER_REFRESH_WIDTH = 40.dp

@Composable
private fun SmallQuotaLine(label: String, quota: Quota?, format: (Long) -> String, labelSize: Int = 12) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = subStyle(labelSize), modifier = GlanceModifier.defaultWeight())
        Text(
            quota?.let { UsageFormat.quotaLine(it, format) } ?: "-",
            style = valueStyle(11), maxLines = 1,
        )
    }
}

@Composable
private fun QuotaRow(label: String, quota: Quota?, format: (Long) -> String, barWidth: Dp) {
    Column(GlanceModifier.fillMaxWidth()) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = subStyle(13), modifier = GlanceModifier.defaultWeight())
            Text(
                quota?.let { UsageFormat.quotaLine(it, format) } ?: "정보 없음",
                style = valueStyle(12), maxLines = 1,
            )
        }
        if (quota != null) {
            Spacer(GlanceModifier.height(5.dp))
            Bar(quota.remainingRatio, barWidth)
        }
    }
}

/** 상태 줄: 실패면 경고 아이콘 + 빨간 글자, 아니면 회색 글자 */
@Composable
private fun StatusLine(status: WidgetStatus) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (status.failed && !status.refreshing) {
            WarningIcon(11.dp)
            Spacer(GlanceModifier.width(3.dp))
        }
        Text(status.long, style = statusStyle(status), maxLines = 1)
    }
}

/** 1×1 시각 줄 앞의 아이콘: 갱신 중이면 도는 표시, 실패면 경고, 아니면 새로고침 */
@Composable
private fun StatusIcon(status: WidgetStatus, size: Dp) {
    when {
        status.refreshing -> CircularProgressIndicator(GlanceModifier.size(size), color = LocalAccent.current)
        status.failed -> WarningIcon(size)
        else -> Image(
            provider = ImageProvider(R.drawable.ic_refresh),
            contentDescription = "새로고침",
            modifier = GlanceModifier.size(size),
            colorFilter = ColorFilter.tint(WidgetColors.sub),
        )
    }
}

@Composable
private fun WarningIcon(size: Dp) {
    Image(
        provider = ImageProvider(R.drawable.ic_warning),
        contentDescription = "갱신 실패",
        modifier = GlanceModifier.size(size),
        colorFilter = ColorFilter.tint(WidgetColors.error),
    )
}

/** 2×1 이상: 오른쪽 위 새로고침. 아이콘 가장자리가 위·오른쪽 16dp에 오도록 40dp 버튼을 5dp 안쪽에 둔다. */
@Composable
private fun CornerRefresh(refreshing: Boolean, refresh: Action) {
    Box(GlanceModifier.fillMaxSize().padding(5.dp), contentAlignment = Alignment.TopEnd) {
        Box(
            modifier = GlanceModifier.size(40.dp).cornerRadius(20.dp).clickable(refresh),
            contentAlignment = Alignment.Center,
        ) {
            if (refreshing) {
                CircularProgressIndicator(GlanceModifier.size(18.dp), color = LocalAccent.current)
            } else {
                Image(
                    provider = ImageProvider(R.drawable.ic_refresh),
                    contentDescription = "새로고침",
                    modifier = GlanceModifier.size(18.dp),
                    colorFilter = ColorFilter.tint(WidgetColors.sub),
                )
            }
        }
    }
}

/** 원형 게이지. 바탕 고리와 남은 비율 고리를 겹치고 가운데에 글자를 둔다. */
@Composable
private fun Ring(ratio: Float, size: Dp, stroke: Dp, content: @Composable () -> Unit) {
    val density = LocalContext.current.resources.displayMetrics.density
    val sizePx = (size.value * density).roundToInt().coerceAtLeast(1)
    val strokePx = stroke.value * density
    Box(GlanceModifier.size(size), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(RingBitmaps.track(sizePx, strokePx)),
            contentDescription = null,
            modifier = GlanceModifier.fillMaxSize(),
            colorFilter = ColorFilter.tint(WidgetColors.track),
        )
        Image(
            provider = ImageProvider(RingBitmaps.arc(sizePx, strokePx, ratio)),
            contentDescription = "남은 비율 ${(ratio * 100).roundToInt()}%",
            modifier = GlanceModifier.fillMaxSize(),
            colorFilter = ColorFilter.tint(LocalAccent.current),
        )
        content()
    }
}

/** 둥근 막대. 위젯 크기를 알고 있어서(SizeMode.Exact) 채운 길이를 dp로 계산한다. */
@Composable
private fun Bar(ratio: Float, width: Dp, height: Dp = 6.dp) {
    Box(GlanceModifier.width(width).height(height).background(WidgetColors.track).cornerRadius(height / 2)) {
        val filled = width * ratio.coerceIn(0f, 1f)
        if (filled > 0.dp) {
            // 아주 짧으면 둥근 끝이 찌그러지지 않게 최소 길이를 막대 높이로 둔다
            Box(
                GlanceModifier.width(maxOf(filled, height)).height(height)
                    .background(LocalAccent.current).cornerRadius(height / 2),
            ) {}
        }
    }
}

@Composable
private fun Message(tiny: Boolean, title: String, subtitle: String? = null) {
    val align = if (tiny) TextAlign.Center else TextAlign.Start
    // 1칸은 좁아서(Pixel ≈82dp) 여백을 줄이고 글자를 한 줄로 고정한다. 넘치면 글자 중간에서 줄이 바뀐다.
    Column(
        modifier = GlanceModifier.fillMaxSize().padding(horizontal = if (tiny) 8.dp else CONTENT_PADDING, vertical = CONTENT_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = if (tiny) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Text(title, style = valueStyle(if (tiny) 12 else 15).copy(textAlign = align), maxLines = if (tiny) 1 else 2)
        if (subtitle != null) {
            Spacer(GlanceModifier.height(4.dp))
            Text(subtitle, style = subStyle(if (tiny) 10 else 11).copy(textAlign = align), maxLines = if (tiny) 1 else 2)
        }
    }
}

/** 런처의 위젯 모서리와 같은 둥글기 (Android 12+). 그 아래 버전은 모서리를 깎을 수 없다. */
private fun GlanceModifier.launcherCorner(): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        this
    }

/**
 * 위젯 글자 크기. 폰의 글자 크기 설정을 따르되 115%까지만 키운다.
 * 위젯 칸은 글자 설정과 상관없이 크기가 그대로라, 더 키우면 1×1에서 "로그인 …"처럼 잘린다.
 */
@Composable
private fun widgetSp(size: Int): TextUnit {
    val fontScale = LocalContext.current.resources.configuration.fontScale
    return (size * minOf(fontScale, MAX_FONT_SCALE) / fontScale).sp
}

private const val MAX_FONT_SCALE = 1.15f

@Composable
private fun valueStyle(sizeSp: Int) =
    TextStyle(color = WidgetColors.text, fontSize = widgetSp(sizeSp), fontWeight = FontWeight.Bold)

@Composable
private fun subStyle(sizeSp: Int) = TextStyle(color = WidgetColors.sub, fontSize = widgetSp(sizeSp))

@Composable
private fun statusStyle(status: WidgetStatus) =
    TextStyle(color = if (status.failed && !status.refreshing) WidgetColors.error else WidgetColors.sub, fontSize = widgetSp(10))
