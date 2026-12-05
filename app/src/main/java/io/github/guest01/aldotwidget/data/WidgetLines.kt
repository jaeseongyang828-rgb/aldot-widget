package io.github.guest01.aldotwidget.data

/**
 * 위젯별 회선 지정 (v1.2.0).
 *
 * 홈 화면에 위젯을 여러 개 놓고 위젯마다 다른 회선(예: 티플러스·모빙·프리티)을 지정해
 * 동시에 각 회선의 사용량을 볼 수 있게 한다. 저장 방식은 두 가지다.
 *
 * - [UsageState.widgetLines]: appWidgetId → 그 위젯이 보여 줄 회선의 entrId
 * - [UsageState.lineSnapshots]: entrId → 그 회선의 마지막 사용량
 *
 * 키로 entrId를 쓰는 이유: entrId는 알닷의 실시간 사용량 조회(real-time?entrId=…)에 그대로 쓰는
 * 회선 식별자라, 저장한 값으로 바로 그 회선을 조회할 수 있다. 로그인 세션이 바뀌어도 같은 회선이면
 * 같은 값이 온다. 저장·비교는 모두 [normalizeLineKey]로 앞뒤 공백을 뗀 값으로 한다.
 * 아래 함수들은 안드로이드에 의존하지 않으므로 단위 테스트로 그대로 확인한다.
 */

/** 회선 식별자를 저장 키로 쓸 수 있게 정리한다(앞뒤 공백 제거). 없거나 빈 값이면 null */
fun normalizeLineKey(entrId: String?): String? = entrId?.trim()?.takeIf { it.isNotEmpty() }

/** 이 위젯에 지정된 회선의 entrId. null이면 앱에서 고른 회선을 따른다 */
fun UsageState.pinnedEntrId(appWidgetId: Int?): String? =
    appWidgetId?.let { widgetLines[it] }?.let(::normalizeLineKey)

/**
 * 지금 화면에 보여 주는 사용량([UsageState.snapshot])의 회선 식별자.
 *
 * 사용량 스냅샷에는 회선 id를 넣지 않았으므로(저장 형식을 그대로 두려고), 그 값이 어느 회선 것인지는
 * 지금 고른 회선([UsageState.activeLine])으로 안다. 로그아웃하면 스냅샷과 함께 지워지는 정보라
 * 사용량에 id를 더 넣을 필요가 없다.
 */
fun UsageState.snapshotEntrId(): String? = normalizeLineKey(activeLine?.entrId)

/** 그 회선으로 마지막에 받아 둔 사용량. 없으면 null */
fun UsageState.lineSnapshot(entrId: String?): UsageSnapshot? {
    val key = normalizeLineKey(entrId) ?: return null
    // 저장 키는 항상 정리한 값이지만, 예전 형식(공백이 남은 키)으로 저장된 값도 찾아 준다
    return lineSnapshots.entries.firstOrNull { normalizeLineKey(it.key) == key }?.value
}

/**
 * 이 위젯의 `↻`를 누를 때 함께 새로고침할 회선들 (v1.3.0).
 *
 * - 위젯 설정 화면에서 체크한 회선이 있으면 그 집합
 * - 체크한 값이 없으면 이 위젯에 지정한 표시 회선 하나 (예전처럼 그 위젯의 값만 받는다)
 * - 표시 회선도 지정하지 않았으면 null: 앱과 마찬가지로 전체를 받는다
 *
 * 저장된 값은 [normalizeLineKey]로 정리해서 돌려준다 (공백이 남은 예전 값도 같은 회선으로 본다).
 */
fun UsageState.refreshTargetsForWidget(appWidgetId: Int?): Set<String>? {
    val checked = appWidgetId?.let { widgetRefreshLines[it] }
        ?.mapNotNull(::normalizeLineKey)
        ?.toSet()
        .orEmpty()
    if (checked.isNotEmpty()) return checked
    // 체크한 회선이 없는 예전 위젯은 표시 회선만 새로고침한다 (v1.2.x까지의 동작과 같다)
    return pinnedEntrId(appWidgetId)?.let { setOf(it) }
}

/**
 * 이 위젯이 지금 "갱신 중"을 보여 줄지 (v1.3.0).
 *
 * 위젯 `↻`는 그 위젯에서 체크한 회선만 받는다. A 회선만 새로고침할 때 다른 회선을 보여 주는
 * B 위젯까지 "갱신 중"으로 바뀌면 잘못된 표시라서, [UsageState.refreshingLines]에 든 회선을 보여 주는
 * 위젯만 표시한다. refreshingLines가 비어 있으면(앱 화면·주기 갱신·전체 갱신) 모든 위젯이 표시한다.
 *
 * 표시 회선을 지정하지 않은 위젯은 앱에서 고른 회선을 보여 주므로, 그 회선이 갱신 중이면 표시한다.
 */
fun UsageState.isWidgetRefreshing(appWidgetId: Int?, now: Long): Boolean {
    if (!RefreshPolicy.isRefreshing(refreshingSince, now)) return false
    if (refreshingLines.isEmpty()) return true
    val shown = pinnedEntrId(appWidgetId) ?: snapshotEntrId() ?: return false
    return refreshingLines.any { normalizeLineKey(it) == shown }
}

/**
 * 이 위젯이 그릴 사용량.
 * 지정이 없으면 앱에서 고른 회선의 스냅샷, 지정이 있으면 그 회선의 스냅샷(아직 받은 값이 없으면 null).
 */
fun UsageState.snapshotForWidget(appWidgetId: Int?): UsageSnapshot? {
    val pinned = pinnedEntrId(appWidgetId) ?: return snapshot
    // 앱에서 고른 회선과 같은 회선이면 따로 저장된 값이 없어도 바로 보여 준다
    if (snapshotEntrId() == pinned) return snapshot
    return lineSnapshot(pinned)
}

/**
 * 홈 화면 위젯을 눌러 앱을 열었을 때, 그 위젯에 지정된 회선으로 앱 화면을 바로 바꾼다 (v1.2.2).
 *
 * 그 회선의 사용량을 이미 받아 두었으면 네트워크를 기다리지 않고 그 값으로 바꾼 새 상태를 돌려준다.
 * 받아 둔 값이 없으면(방금 지정했거나 아직 한 번도 받지 않음) null을 돌려준다: 호출한 쪽이 조회한다.
 *
 * 앱에서 고른 회선(selectedEntrId)과 지금 보여 주는 값(snapshot)만 바꾼다. 받아 둔 값의 시각(fetchedAt)은
 * 그대로라, 화면에는 그 값이 언제 받아진 것인지도 함께 보인다.
 */
fun UsageState.showingLine(entrId: String?): UsageState? {
    val key = normalizeLineKey(entrId) ?: return null
    // 지금 보여 주는 값이 그 회선 것이면 그것을 먼저 쓴다 (위젯이 그릴 값을 고르는 순서와 같다)
    val cached = snapshot?.takeIf { snapshotEntrId() == key }
        ?: lineSnapshot(key)
        ?: return null
    // 회선 목록에 없는 값(해지된 회선 등)이면 고른 회선은 그대로 두고 사용량만 바꾼다
    val line = lines.firstOrNull { normalizeLineKey(it.entrId) == key }
    return copy(selectedEntrId = line?.entrId ?: selectedEntrId, snapshot = cached)
}

/** 위젯 왼쪽 위에 쓸 회선 이름: 통신사 → 요금제 → 번호 순서 */
fun UsageState.lineName(entrId: String?): String? {
    val key = normalizeLineKey(entrId) ?: return null
    val snapshot = snapshot?.takeIf { snapshotEntrId() == key } ?: lineSnapshot(key)
    val line = lines.firstOrNull { normalizeLineKey(it.entrId) == key }
    return listOfNotNull(
        snapshot?.partnerName,
        line?.carrierName,
        snapshot?.planName,
        line?.planName,
        snapshot?.phoneMasked ?: line?.phoneMasked ?: key,
    ).firstOrNull { it.isNotBlank() }
}

/** 위젯에 지정된 회선의 이름과 번호. 지정이 없으면 null (앱에서 고른 회선을 따르는 위젯) */
data class WidgetLineInfo(val name: String, val detail: String?)

fun UsageState.widgetLineInfo(appWidgetId: Int?): WidgetLineInfo? {
    val pinned = pinnedEntrId(appWidgetId) ?: return null
    val name = lineName(pinned) ?: pinned
    val snapshot = snapshot?.takeIf { snapshotEntrId() == pinned } ?: lineSnapshot(pinned)
    val line = lines.firstOrNull { normalizeLineKey(it.entrId) == pinned }
    val phone = snapshot?.phoneMasked ?: line?.phoneMasked ?: pinned
    return WidgetLineInfo(name = name, detail = phone.takeIf { it.isNotBlank() && it != name })
}

/**
 * 위젯 위쪽에 통신사 이름과 함께 보여 줄 마스킹 번호 (v1.3.2).
 *
 * 같은 통신사의 회선을 여러 개 쓰면(예: 티플러스 두 회선) 이름만으로는 그 위젯이 어느 회선인지
 * 구분되지 않는다. 그 위젯이 그리는 사용량에 번호가 없으면 위젯에 지정된 회선(지정이 없으면 앱에서
 * 고른 회선)의 회선 목록에서 찾는다. 번호를 끝내 모르면 null이라 이름만 그린다.
 */
fun UsageState.widgetPhone(appWidgetId: Int?): String? {
    val pinned = pinnedEntrId(appWidgetId)
    val line = if (pinned != null) {
        lines.firstOrNull { normalizeLineKey(it.entrId) == pinned }
    } else {
        activeLine
    }
    return snapshotForWidget(appWidgetId)?.phoneMasked.carrierOrNull()
        ?: line?.phoneMasked.carrierOrNull()
}

/** 위젯 회선 선택에서 고를 수 있는 회선: entrId를 알아야 그 회선으로 조회할 수 있다 */
fun pinnableLines(state: UsageState): List<UsageLine> =
    state.lines.filter { normalizeLineKey(it.entrId) != null }

/**
 * 위젯을 처음 홈 화면에 놓을 때 미리 골라 둘 회선 (v1.2.1).
 *
 * 아직 어느 위젯에도 지정하지 않은 회선 중 첫 번째를 고른다. 위젯을 여러 개 이어서 놓을 때
 * 회선이 겹치지 않고 하나씩 채워져, 고르지 않고 저장해도 위젯마다 다른 회선이 보인다.
 * 고를 회선이 남아 있지 않으면(모든 회선을 다른 위젯이 이미 쓴 경우) null: "앱에서 고른 회선 따라가기".
 */
fun defaultEntrIdForNewWidget(state: UsageState, appWidgetId: Int?): String? {
    // 이 위젯에 이미 지정한 회선은 빼고 본다 (지정돼 있으면 그 값을 쓰는 쪽에서 먼저 처리한다)
    val assigned = state.widgetLines
        .filterKeys { it != appWidgetId }
        .values
        .mapNotNull(::normalizeLineKey)
        .toSet()
    return pinnableLines(state)
        .mapNotNull { normalizeLineKey(it.entrId) }
        .firstOrNull { it !in assigned }
}
