package io.github.guest01.aldotwidget.data

import io.github.guest01.aldotwidget.data.api.AldotApi
import io.github.guest01.aldotwidget.data.api.AldotException
import java.time.Instant

/** 한 번 조회한 결과: 지금 보고 있는 회선의 사용량과, 고를 수 있는 전체 회선 목록 */
data class UsageFetch(
    val snapshot: UsageSnapshot,
    /** 이 계정의 모든 회선 (식별값이 있는 것만). 화면의 회선 선택 목록에 쓴다 */
    val lines: List<UsageLine>,
    /** 이 사용량을 가져온 회선의 entrId. 다음 조회부터 이 회선을 먼저 본다 */
    val entrId: String,
)

/**
 * 지금 볼 회선을 고른다. 저장된 선택이 아직 목록에 있으면 그 회선,
 * 처음이거나 고른 회선이 사라졌으면(해지·변경) 첫 번째 회선.
 */
fun pickLine(lines: List<UsageLine>, selectedEntrId: String?): UsageLine? =
    lines.firstOrNull { it.entrId == selectedEntrId } ?: lines.firstOrNull()

/**
 * 이 계정의 대표회선 (v1.4.2).
 *
 * 통신사 사이트에서 대표회선을 바꾸면 회선 목록에서 대표 표시가 옮겨 간다. 알닷이 대표 여부를
 * 내려주지 않으면([UsageLine.primary]가 모두 false) 지금까지처럼 목록 첫 번째 회선을 대표회선으로 본다.
 */
fun primaryLine(lines: List<UsageLine>): UsageLine? =
    lines.firstOrNull { it.primary } ?: lines.firstOrNull()

/**
 * 사용자가 끌어서 정한 순서([lineOrder], entrId 목록)대로 회선을 늘어놓는다 (v1.4.2).
 *
 * - [lineOrder]에 없는 회선(새로 생긴 회선)은 서버가 준 순서 그대로 뒤에 붙는다
 * - [lineOrder]에만 있고 목록에 없는 값(해지된 회선)은 무시한다
 * - 순서를 정한 적이 없으면 서버가 준 순서 그대로다
 */
fun orderedLines(lines: List<UsageLine>, lineOrder: List<String>): List<UsageLine> {
    if (lines.size < 2 || lineOrder.isEmpty()) return lines
    val rank = LinkedHashMap<String, Int>()
    lineOrder.forEachIndexed { index, key ->
        val normalized = normalizeLineKey(key) ?: return@forEachIndexed
        if (normalized !in rank) rank[normalized] = index
    }
    if (rank.isEmpty()) return lines
    // 같은 순위(순서에 없는 회선)끼리는 서버가 준 순서를 지키도록 원래 자리로 비교한다
    return lines.withIndex()
        .sortedWith(compareBy({ rank[normalizeLineKey(it.value.entrId)] ?: Int.MAX_VALUE }, { it.index }))
        .map { it.value }
}

/** 저장해 둔 순서([UsageState.lineOrder])를 적용한 회선 목록. 화면과 위젯 설정이 이 순서를 보여 준다 */
fun UsageState.linesInOrder(): List<UsageLine> = orderedLines(lines, lineOrder)

/**
 * 끌어서 바꾼 순서를 [UsageState.lineOrder]에 저장할 값으로 다듬는다.
 * 목록에 없는 회선(해지된 회선)은 빼고, 같은 회선이 두 번 들어오면 앞의 것만 쓴다.
 */
fun lineOrderOf(lines: List<UsageLine>, order: List<String>): List<String> {
    val known = lines.mapNotNull { normalizeLineKey(it.entrId) }.toSet()
    return order.mapNotNull(::normalizeLineKey).distinct().filter { it in known }
}

/**
 * 사용량을 가져오는 곳. [UsageSync]는 이 인터페이스로만 조회해서, 안드로이드 없이 가짜 조회로도
 * "갱신 중 표시 정리" 같은 흐름을 단위 시험할 수 있다 (v1.2.1).
 */
interface UsageGateway {
    suspend fun fetchUsage(selectedEntrId: String? = null): UsageFetch
    suspend fun fetchUsageForLine(line: UsageLine): UsageSnapshot
    suspend fun extendSession()
}

/**
 * 화면(ViewModel)과 위젯·백그라운드 작업이 공통으로 쓰는 데이터 진입점.
 * 지금은 API만 감싸지만, 2단계에서 마지막 스냅샷 저장이 여기에 추가된다.
 */
class UsageRepository(private val api: AldotApi) : UsageGateway {

    /** 회선 정보 → 실시간 사용량 순서로 조회한다. 고른 회선이 없으면 첫 번째 회선을 본다. */
    override suspend fun fetchUsage(selectedEntrId: String?): UsageFetch {
        val lines = api.lineInfo().entrSvcList.toUsageLines()
        val line = pickLine(lines, selectedEntrId) ?: throw AldotException.NoLine()
        return UsageFetch(fetchUsageForLine(line), lines, line.entrId)
    }

    /**
     * 이미 받아 둔 회선 목록의 한 줄로 그 회선의 사용량만 조회한다 (v1.2.0).
     * 회선 목록 API를 다시 부르지 않아 위젯 회선 여러 개를 이어서 받을 때 빠르다 (WidgetLineSync).
     */
    override suspend fun fetchUsageForLine(line: UsageLine): UsageSnapshot =
        api.realTime(line.entrId, line.xuserId).toSnapshot(line, Instant.now())

    /** 로그인을 2시간 연장한다. */
    override suspend fun extendSession() = api.refreshSession()

    /** 로그인된 상태인지 가볍게 확인한다 (회선 정보 API가 성공하는지). */
    suspend fun isLoggedIn(): Boolean = try {
        api.lineInfo()
        true
    } catch (e: AldotException.NeedLogin) {
        false
    }
}
