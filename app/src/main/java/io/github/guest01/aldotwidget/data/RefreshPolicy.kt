package io.github.guest01.aldotwidget.data

/**
 * 사용자가 직접 누르는 새로고침 규칙.
 *
 * - 3초에 한 번만 받는다. 위젯을 연타해도 알닷 서버에 요청이 몰리지 않게 하려는 것이다 (v1.3.1에서 1분 → 3초).
 * - "갱신 중" 표시는 2분이 지나면 끝난 것으로 본다. 시스템이 백그라운드 작업을 강제로 끝내거나 앱이 죽어
 *   표시를 지우지 못해도 위젯이 "갱신 중"에 머물지 않게 하는 안전장치다 (v1.2.1).
 *   위젯 회선을 이어 받는 전체 한도(45초)와 회선 하나 조회 시간(최대 30초)보다 넉넉한 값이다.
 */
object RefreshPolicy {
    const val COOLDOWN_MILLIS = 3_000L
    private const val REFRESHING_TIMEOUT_MILLIS = 2 * 60_000L

    fun canRequest(lastRequestedAt: Long?, now: Long): Boolean =
        // 시계가 뒤로 돌아간 경우(lastRequestedAt > now)도 막지 않는다
        lastRequestedAt == null || now - lastRequestedAt >= COOLDOWN_MILLIS || lastRequestedAt > now

    fun isRefreshing(refreshingSince: Long?, now: Long): Boolean =
        refreshingSince != null && now - refreshingSince in 0 until REFRESHING_TIMEOUT_MILLIS
}
