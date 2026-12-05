package io.github.guest01.aldotwidget.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 위젯에 지정된 다른 회선들의 사용량을 차례로 받아 오는 일 (v1.2.0).
 *
 * 위젯 버튼·자동 갱신·앱 화면의 새로고침이 모두 [UsageSync.refreshLocked]를 거친다. 그래서 앱에서 고른
 * 회선을 먼저 받은 뒤, 위젯에 지정된 나머지 회선을 순서대로 이어서 받아 [UsageState.lineSnapshots]에 남긴다.
 * 회선 수만큼 느려지므로 전체 시간에 한도를 두고, 한 회선이 늦거나 실패해도 나머지는 계속 받는다.
 *
 * 알닷은 회선마다 entrId·xuserId로 실시간 사용량을 바로 받을 수 있어서([UsageRepository.fetchUsageForLine])
 * 회선 하나에 요청 한 번이면 끝난다. 회선 목록 API를 회선마다 다시 부르지 않는다.
 *
 * 사이트 조회 자체는 [fetch]로 받는다. 그래서 안드로이드 없이 가짜 조회로도 시험할 수 있다.
 *
 * @param perLineTimeoutMillis 회선 한 개에 걸리는 최대 시간 (넘으면 그 회선만 건너뛴다)
 * @param totalBudgetMillis 이 일에 쓸 수 있는 전체 시간. 남은 시간이 없으면 나머지 회선은 다음 갱신으로 미룬다
 * @param now 현재 시각(밀리초). 시험에서 시간을 마음대로 흘려보내려고 넣어 둔다
 */
class WidgetLineSync(
    private val perLineTimeoutMillis: Long = PER_LINE_TIMEOUT_MILLIS,
    private val totalBudgetMillis: Long = TOTAL_BUDGET_MILLIS,
    private val now: () -> Long = System::currentTimeMillis,
) {

    /**
     * 위젯에 지정된 회선 중 [mainEntrId](앱에서 고른 회선)를 뺀 나머지를 순서대로 받아 [onSnapshot]에 넘긴다.
     * 성공한 회선은 그 자리에서 바로 넘기므로, 중간에 실패하거나 취소돼도 이미 받은 회선은 남는다.
     *
     * @param fetch 회선 하나(회선 목록의 그 줄)를 조회한다. 줄은 목록에서 entrId로 찾은 것이며,
     *   목록에 없는 회선(계정에서 사라졌거나 목록을 아직 못 받은 경우)은 조회하지 않고 건너뛴다
     * @return 이번에 채운 회선 수
     */
    suspend fun sync(
        state: UsageState,
        mainEntrId: String?,
        fetch: suspend (line: UsageLine) -> UsageSnapshot,
        onSnapshot: suspend (entrId: String, snapshot: UsageSnapshot) -> Unit,
    ): Int {
        val keys = pendingEntrIds(state, mainEntrId)
        if (keys.isEmpty()) return 0
        val started = now()
        var refreshed = 0
        for (key in keys) {
            val left = totalBudgetMillis - (now() - started)
            if (left <= 0) break
            // entrId는 회선마다 고정이지만, xuserId는 목록에 있는 값을 써야 해서 줄을 찾아 넘긴다
            val line = state.lines.firstOrNull { normalizeLineKey(it.entrId) == key } ?: continue
            val snapshot = try {
                withTimeoutOrNull(minOf(perLineTimeoutMillis, left)) { fetch(line) }
            } catch (e: CancellationException) {
                // 화면이 닫히는 등 진짜 취소는 그대로 알린다 (이 회선만의 시간 초과는 withTimeoutOrNull이 null로 준다)
                throw e
            } catch (e: Exception) {
                // 한 회선의 오류(서버 오류·응답 형식 등)는 그 회선만 건너뛴다
                null
            } ?: continue
            onSnapshot(key, snapshot)
            refreshed++
        }
        return refreshed
    }

    companion object {
        /**
         * 회선 한 개 조회에 걸리는 최대 시간. 알닷은 회선 하나가 요청 한 번이라 몇 초면 끝난다.
         * 10초가 지나도 응답이 없으면 그 회선만 건너뛴다
         */
        const val PER_LINE_TIMEOUT_MILLIS = 10_000L

        /**
         * 회선을 여러 개 돌아도 전체 갱신이 이 시간을 넘지 않게 한다.
         * 회선 다섯 개를 한 번에 받아도 화면이 "갱신 중"에 오래 머물지 않게 하려는 값이다
         */
        const val TOTAL_BUDGET_MILLIS = 45_000L
    }
}

/**
 * 이번 갱신에서 채워야 할 회선의 entrId들: 위젯에 지정된 회선 중 앱에서 고른 회선([mainEntrId])을 뺀 값.
 * 같은 회선을 여러 위젯이 지정했어도 한 번만 받는다.
 */
fun pendingEntrIds(state: UsageState, mainEntrId: String?): List<String> {
    val main = normalizeLineKey(mainEntrId)
    return state.widgetLines.entries
        // 위젯 번호(appWidgetId) 순서로 돌아서 결과도 늘 같은 순서다 (시험·로그를 단순하게)
        .sortedBy { it.key }
        .mapNotNull { normalizeLineKey(it.value) }
        .distinct()
        .filter { it != main }
}
