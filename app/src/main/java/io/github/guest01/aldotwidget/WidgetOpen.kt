package io.github.guest01.aldotwidget

import android.content.Intent
import android.net.Uri

/**
 * 홈 화면 위젯을 눌러 앱을 열 때, 그 위젯에 지정된 회선을 함께 넘기는 규칙 (v1.2.2).
 *
 * 위젯의 PendingIntent는 Intent의 action·data·component가 같으면 같은 것으로 취급된다.
 * extra만 다르게 하면 나중에 만든 위젯의 PendingIntent가 앞의 것을 덮어써서, 어느 위젯을 눌러도
 * 마지막에 만든 위젯의 회선으로 열린다. 그래서 회선(entrId)과 위젯 id를 data URI에도 함께 넣는다
 * (`aldotwidget://open?entrId=…&appWidgetId=7`).
 */
object WidgetOpen {
    /** MainActivity에 회선을 넘기는 extra의 이름. data URI의 entrId와 같은 값이다 */
    const val EXTRA_ENTR_ID = "io.github.guest01.aldotwidget.extra.OPEN_ENTR_ID"

    private const val SCHEME = "aldotwidget"
    private const val HOST = "open"
    private const val QUERY_ENTR_ID = "entrId"
    private const val QUERY_WIDGET = "appWidgetId"

    /**
     * 위젯마다 다른 data URI. 위젯 id를 모르는 미리보기에서는 회선만으로 만든다.
     * 회선을 지정하지 않은 위젯(앱에서 고른 회선을 따르는 위젯)은 위젯 id만 들어간다.
     */
    fun uri(entrId: String?, appWidgetId: Int?): Uri {
        val builder = Uri.Builder().scheme(SCHEME).authority(HOST)
        entrId?.trim()?.takeIf { it.isNotEmpty() }?.let { builder.appendQueryParameter(QUERY_ENTR_ID, it) }
        appWidgetId?.let { builder.appendQueryParameter(QUERY_WIDGET, it.toString()) }
        return builder.build()
    }

    /** 앱을 연 Intent에서 회선을 읽는다. extra를 먼저 보고, 없으면 data URI의 entrId를 쓴다 */
    fun entrIdFrom(intent: Intent?): String? =
        entrId(intent?.getStringExtra(EXTRA_ENTR_ID), intent?.data)

    /** 넘어온 값에서 회선을 고른다. 없거나 비어 있으면 null */
    fun entrId(extra: String?, data: Uri?): String? =
        (extra?.takeIf { it.isNotBlank() } ?: data?.getQueryParameter(QUERY_ENTR_ID))
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
}
