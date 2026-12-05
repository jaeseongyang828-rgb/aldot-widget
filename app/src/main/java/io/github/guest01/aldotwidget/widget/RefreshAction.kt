package io.github.guest01.aldotwidget.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import io.github.guest01.aldotwidget.AldotApp

/**
 * 위젯의 새로고침 버튼 (v1.3.0에서 자기 위젯 번호를 함께 넘긴다).
 * 직접 조회하지 않고 "갱신 중" 표시와 백그라운드 작업 예약만 한다 (위젯 콜백은 실행 시간이 짧다).
 *
 * 어느 위젯의 버튼인지 알아야 그 위젯에서 체크한 회선만 받을 수 있다. 버튼을 만들 때 넘긴
 * [APP_WIDGET_ID]를 읽고, 없으면(예전에 놓인 위젯 등) Glance가 알려 주는 번호를 쓴다.
 */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = parameters[APP_WIDGET_ID]
            ?: runCatching { GlanceAppWidgetManager(context).getAppWidgetId(glanceId) }.getOrNull()
        (context.applicationContext as AldotApp).container.usageSync.requestWidgetRefresh(appWidgetId)
    }
}

/** 위젯 버튼이 자기 위젯 번호(appWidgetId)를 실어 보내는 열쇠. 위젯을 만들 때도 같은 열쇠를 쓴다 */
val APP_WIDGET_ID = ActionParameters.Key<Int>("appWidgetId")
