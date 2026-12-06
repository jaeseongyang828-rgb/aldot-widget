package io.github.guest01.aldotwidget.data

/**
 * 위젯별 꾸미기 (v1.4.0): 막대 색과 배경 불투명도.
 *
 * 홈 화면에 위젯을 여러 개 놓으면 위젯마다 다른 색을 쓰고 싶을 때가 있다 (회선 구분용 등).
 * 저장 방식은 두 가지다.
 *
 * - [UsageState.widgetCustomColors]: appWidgetId → 그 위젯의 커스텀 색 ARGB (v1.4.1)
 * - [UsageState.widgetColors]: appWidgetId → 그 위젯의 막대 색([ThemeColor], v1.4.0)
 * - [UsageState.widgetOpacities]: appWidgetId → 그 위젯의 배경 불투명도(0..100)
 *
 * 색은 커스텀 → 위젯 테마 색 → 앱 커스텀 색 → 앱 테마 색 순서로 고른다 ([widgetAccent]).
 * 값이 없으면 앱의 테마 색과 100%(불투명)를 쓴다. 위젯을 지우면 Receivers.onDeleted가
 * 그 위젯의 값을 함께 지운다. 아래 함수들은 안드로이드에 의존하지 않으므로 단위 테스트로 확인한다.
 */

/** 위젯 배경 불투명도 기본값(%) — 지정이 없을 때 */
const val DEFAULT_WIDGET_OPACITY = 100

/** 불투명도로 쓸 수 있는 범위 */
val WIDGET_OPACITY_RANGE = 0..100

/**
 * 이 위젯의 막대 색. 위젯에 지정한 색이 없으면 앱의 테마 색([fallback])을 따른다.
 */
fun UsageState.widgetColor(appWidgetId: Int?, fallback: ThemeColor): ThemeColor =
    appWidgetId?.let { widgetColors[it] } ?: fallback

/**
 * 앱·위젯이 그릴 강조색. 옛 테마 색([ThemeColor])은 밝은 화면용 [day]와 어두운 화면용 [night]가
 * 다르지만, 커스텀 색은 사용자가 고른 그 색 하나를 day/night 모두에 쓴다 (같은 값).
 */
data class AccentColor(val day: Int, val night: Int) {
    /** 화면 밝기에 상관없이 같은 색을 쓰는 커스텀 색인지 */
    val isCustom: Boolean get() = day == night
}

fun ThemeColor.toAccent(): AccentColor = AccentColor(day.toInt(), night.toInt())

/** 앱 화면의 강조색: 앱 커스텀 색 → 앱 테마 색 */
fun AppSettings.appAccent(): AccentColor = customColorArgb?.let { AccentColor(it, it) } ?: themeColor.toAccent()

/**
 * 이 위젯의 강조색 (v1.4.1).
 * 위젯 커스텀 색 → 위젯 테마 색(v1.4.0) → 앱 커스텀 색 → 앱 테마 색 순서다.
 */
fun UsageState.widgetAccent(appWidgetId: Int?, settings: AppSettings): AccentColor {
    appWidgetId?.let { id ->
        widgetCustomColors[id]?.let { return AccentColor(it, it) }
        widgetColors[id]?.let { return it.toAccent() }
    }
    return settings.appAccent()
}

/**
 * 이 위젯의 배경 불투명도(0..100). 지정이 없으면 [DEFAULT_WIDGET_OPACITY].
 * 예전에 저장된 값이나 잘못된 값이 범위를 벗어나면 범위 안으로 당겨 쓴다 (위젯이 투명해져 안 보이는 일이 없게).
 */
fun UsageState.widgetOpacity(appWidgetId: Int?): Int =
    (appWidgetId?.let { widgetOpacities[it] } ?: DEFAULT_WIDGET_OPACITY).coerceIn(WIDGET_OPACITY_RANGE)

/** 불투명도(%)를 배경 알파(0f..1f)로 바꾼다. 100%면 1f(완전 불투명) */
fun opacityAlpha(percent: Int): Float = percent.coerceIn(WIDGET_OPACITY_RANGE) / 100f
