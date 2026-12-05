package io.github.guest01.aldotwidget.data

/**
 * 위젯별 꾸미기 (v1.4.0): 막대 색과 배경 불투명도.
 *
 * 홈 화면에 위젯을 여러 개 놓으면 위젯마다 다른 색을 쓰고 싶을 때가 있다 (회선 구분용 등).
 * 저장 방식은 두 가지다.
 *
 * - [UsageState.widgetColors]: appWidgetId → 그 위젯의 막대 색([ThemeColor])
 * - [UsageState.widgetOpacities]: appWidgetId → 그 위젯의 배경 불투명도(0..100)
 *
 * 둘 다 값이 없으면 앱의 테마 색과 100%(불투명)를 쓴다. 위젯을 지우면 Receivers.onDeleted가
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
 * 이 위젯의 배경 불투명도(0..100). 지정이 없으면 [DEFAULT_WIDGET_OPACITY].
 * 예전에 저장된 값이나 잘못된 값이 범위를 벗어나면 범위 안으로 당겨 쓴다 (위젯이 투명해져 안 보이는 일이 없게).
 */
fun UsageState.widgetOpacity(appWidgetId: Int?): Int =
    (appWidgetId?.let { widgetOpacities[it] } ?: DEFAULT_WIDGET_OPACITY).coerceIn(WIDGET_OPACITY_RANGE)

/** 불투명도(%)를 배경 알파(0f..1f)로 바꾼다. 100%면 1f(완전 불투명) */
fun opacityAlpha(percent: Int): Float = percent.coerceIn(WIDGET_OPACITY_RANGE) / 100f
