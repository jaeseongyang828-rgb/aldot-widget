package io.github.guest01.aldotwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * 위젯별 회선 지정 (v1.2.0): appWidgetId → 회선(entrId) 매핑과, 그 위젯이 그릴 스냅샷 고르기.
 * entrId는 저장 키로 쓰이므로 앞뒤 공백을 뗀 값으로 비교한다.
 */
class WidgetLinesTest {

    private fun snapshot(
        phone: String?,
        partner: String? = null,
        plan: String? = "요금제",
        used: Long = 1_000,
    ) = UsageSnapshot(
        phoneMasked = phone,
        partnerName = partner,
        planName = plan,
        periodStart = "2026.12.01",
        periodEnd = "2026.12.31",
        remainDays = 26,
        data = Quota(total = 10_000, used = used),
        voice = Quota(total = 100, used = 1),
        sms = Quota(total = 100, used = 1),
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    private val lines = listOf(
        UsageLine(entrId = "E1", xuserId = "X1", phoneMasked = "010-11**-11**", planName = "요금제 A", carrierName = "티플러스"),
        UsageLine(entrId = "E2", xuserId = "X2", phoneMasked = "010-22**-22**", planName = "요금제 B", carrierName = "모빙"),
        UsageLine(entrId = "E3", xuserId = "X3", phoneMasked = "010-33**-33**", planName = "요금제 C", carrierName = "프리티"),
    )

    @Test
    fun `회선 식별자는 앞뒤 공백을 떼고 키로 쓴다`() {
        assertEquals("E1", normalizeLineKey(" E1 "))
        assertNull(normalizeLineKey("   "))
        assertNull(normalizeLineKey(null))
    }

    @Test
    fun `지정이 없는 위젯은 앱에서 고른 회선을 따른다`() {
        val appSnapshot = snapshot("010-11**-11**", "티플러스")
        val state = UsageState(snapshot = appSnapshot, status = SyncStatus.OK, lines = lines, selectedEntrId = "E1")
        assertNull(state.pinnedEntrId(7))
        assertEquals(appSnapshot, state.snapshotForWidget(7))
        assertNull(state.widgetLineInfo(7))
        assertEquals(appSnapshot, state.snapshotForWidget(null))
    }

    @Test
    fun `지정된 위젯은 그 회선의 스냅샷을 그린다`() {
        val appSnapshot = snapshot("010-11**-11**", "티플러스")
        val other = snapshot("010-22**-22**", "모빙", used = 7_000)
        val state = UsageState(
            snapshot = appSnapshot,
            status = SyncStatus.OK,
            lines = lines,
            selectedEntrId = "E1",
            lineSnapshots = mapOf("E2" to other),
            widgetLines = mapOf(7 to "E2"),
        )
        assertEquals("E2", state.pinnedEntrId(7))
        assertEquals(other, state.snapshotForWidget(7))
        // 앱 화면은 그대로 앱에서 고른 회선이다
        assertEquals(appSnapshot, state.snapshotForWidget(8))
        assertEquals(appSnapshot, state.snapshot)
    }

    @Test
    fun `아직 그 회선의 사용량을 받지 않았으면 null이라 안내 화면을 그린다`() {
        val state = UsageState(
            snapshot = snapshot("010-11**-11**", "티플러스"),
            status = SyncStatus.OK,
            lines = lines,
            selectedEntrId = "E1",
            widgetLines = mapOf(7 to "E2"),
        )
        assertNull(state.snapshotForWidget(7))
        val info = state.widgetLineInfo(7)
        assertEquals("모빙", info?.name)
        assertEquals("010-22**-22**", info?.detail)
    }

    @Test
    fun `지정한 회선이 앱에서 고른 회선과 같으면 앱 스냅샷을 바로 쓴다`() {
        // 앱에서 그 회선을 보고 있으면 lineSnapshots에 따로 저장돼 있지 않아도 값이 있다
        val appSnapshot = snapshot("010-11**-11**", "티플러스")
        val state = UsageState(
            snapshot = appSnapshot,
            status = SyncStatus.OK,
            lines = lines,
            selectedEntrId = "E1",
            widgetLines = mapOf(7 to "E1"),
        )
        assertEquals(appSnapshot, state.snapshotForWidget(7))
    }

    @Test
    fun `저장된 키에 공백이 있어도 같은 회선으로 찾는다`() {
        val other = snapshot("010-22**-22**", "모빙")
        val state = UsageState(
            lines = lines,
            lineSnapshots = mapOf(" E2 " to other),
            widgetLines = mapOf(7 to "E2"),
        )
        assertEquals(other, state.snapshotForWidget(7))
    }

    @Test
    fun `위젯 이름은 통신사 요금제 번호 순서로 고른다`() {
        val state = UsageState(
            lines = listOf(lines[1].copy(carrierName = null)),
            widgetLines = mapOf(7 to "E2"),
        )
        // 통신사를 모르면 요금제 이름
        assertEquals("요금제 B", state.widgetLineInfo(7)?.name)

        val noPlan = UsageState(
            lines = listOf(lines[1].copy(carrierName = null, planName = null)),
            widgetLines = mapOf(7 to "E2"),
        )
        // 그것도 없으면 번호
        assertEquals("010-22**-22**", noPlan.widgetLineInfo(7)?.name)
        assertNull(noPlan.widgetLineInfo(7)?.detail)
    }

    @Test
    fun `받아 둔 사용량이 있으면 그 통신사 이름을 위젯 이름으로 쓴다`() {
        val fetched = snapshot("010-22**-22**", "모빙")
        val state = UsageState(
            lines = lines,
            lineSnapshots = mapOf("E2" to fetched),
            widgetLines = mapOf(7 to "E2"),
        )
        assertEquals("모빙", state.widgetLineInfo(7)?.name)
    }

    @Test
    fun `위젯에 함께 보여 줄 번호는 그 위젯 회선의 것을 고른다`() {
        // 지정된 위젯은 그 회선의 번호 (앱에서 고른 회선과 달라도)
        val state = UsageState(
            snapshot = snapshot("010-11**-11**", "티플러스"),
            lines = lines,
            selectedEntrId = "E1",
            lineSnapshots = mapOf("E2" to snapshot("010-22**-22**", "모빙")),
            widgetLines = mapOf(7 to "E2"),
        )
        assertEquals("010-22**-22**", state.widgetPhone(7))
        // 지정이 없는 위젯은 앱에서 고른 회선의 번호
        assertEquals("010-11**-11**", state.widgetPhone(8))
    }

    @Test
    fun `위젯 사용량에 번호가 비어 있으면 회선 목록의 번호를 쓴다`() {
        val state = UsageState(
            lines = lines,
            lineSnapshots = mapOf("E2" to snapshot(phone = null, partner = "모빙")),
            widgetLines = mapOf(7 to "E2"),
        )
        assertEquals("010-22**-22**", state.widgetPhone(7))
    }

    @Test
    fun `번호를 모르는 위젯에는 다른 회선 번호를 보여 주지 않는다`() {
        // 지정한 회선이 목록에서 사라졌으면(해지 등) 앱에서 보던 회선의 번호를 대신 쓰지 않는다
        val state = UsageState(
            snapshot = snapshot("010-11**-11**", "티플러스"),
            lines = lines,
            selectedEntrId = "E1",
            widgetLines = mapOf(7 to "E9"),
        )
        assertNull(state.widgetPhone(7))
    }

    @Test
    fun `회선 선택지에는 식별값이 있는 회선만 넣는다`() {
        val state = UsageState(lines = lines + UsageLine(entrId = " ", xuserId = "X9", planName = "번호 없음"))
        assertEquals(3, pinnableLines(state).size)
        assertTrue(pinnableLines(state).none { it.planName == "번호 없음" })
    }

    @Test
    fun `새 위젯은 아직 지정하지 않은 첫 회선을 기본으로 고른다`() {
        // 첫 위젯: 아직 아무 회선도 지정하지 않았으니 첫 회선
        assertEquals("E1", defaultEntrIdForNewWidget(UsageState(lines = lines), 7))
        // 두 번째 위젯: 첫 회선은 이미 7번 위젯이 쓰고 있으니 다음 회선
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "E1"))
        assertEquals("E2", defaultEntrIdForNewWidget(state, 8))
        // 세 번째 위젯: 남은 회선
        assertEquals("E3", defaultEntrIdForNewWidget(state.copy(widgetLines = mapOf(7 to "E1", 8 to "E2")), 9))
    }

    @Test
    fun `새 위젯의 기본 회선은 식별값이 있는 회선에서만 고른다`() {
        val state = UsageState(lines = listOf(UsageLine(entrId = " ", xuserId = "X9", planName = "번호 없음")) + lines)
        assertEquals("E1", defaultEntrIdForNewWidget(state, 7))
    }

    @Test
    fun `모든 회선을 다른 위젯이 쓰고 있으면 기본 선택을 두지 않는다`() {
        // 겹쳐 보이느니 "앱에서 고른 회선 따라가기"로 두는 편이 낫다
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "E1", 8 to "E2", 9 to "E3"))
        assertNull(defaultEntrIdForNewWidget(state, 10))
        // 회선 목록이 비어 있으면(로그인 전) 고를 것도 없다
        assertNull(defaultEntrIdForNewWidget(UsageState(), 7))
    }

    @Test
    fun `이 위젯이 이미 쓴 회선은 다른 위젯 몫으로 세지 않는다`() {
        // 이 위젯에 지정된 회선은 자기 몫이라, 아직 아무도 쓰지 않은 첫 회선으로 다시 고른다
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "E1"))
        assertEquals("E1", defaultEntrIdForNewWidget(state, 7))
        // 다른 새 위젯에게는 7번 위젯이 쓴 E1 다음 회선을 준다
        assertEquals("E2", defaultEntrIdForNewWidget(state, 8))
    }

    @Test
    fun `예전에 지정한 위젯이 가리키던 회선이 사라지면 안내 화면을 그린다`() {
        // 회선 목록에서 빠진 entrId가 widgetLines에 남아 있어도, 그 회선의 스냅샷이 없으면 안내 화면이다
        val state = UsageState(
            snapshot = snapshot("010-11**-11**", "티플러스"),
            status = SyncStatus.OK,
            lines = lines,
            selectedEntrId = "E1",
            widgetLines = mapOf(7 to "E99"),
        )
        assertNull(state.snapshotForWidget(7))
        assertEquals("E99", state.widgetLineInfo(7)?.name)
    }

    @Test
    fun `예전 저장 형식(새 필드 없음)도 그대로 읽고, 새 필드는 저장했다 읽어도 같다`() {
        // v1.1.3까지 저장된 JSON에는 lineSnapshots·widgetLines가 없다
        val old = """{"status":"OK","lines":[],"selectedEntrId":"E1"}"""
        val decoded = UsageStateJson.decode(old)
        assertEquals(SyncStatus.OK, decoded.status)
        assertEquals("E1", decoded.selectedEntrId)
        assertTrue(decoded.lineSnapshots.isEmpty())
        assertTrue(decoded.widgetLines.isEmpty())
        // v1.2.1까지 저장된 JSON에는 widgetRefreshLines·refreshingLines가 없다 (v1.3.0)
        assertTrue(decoded.widgetRefreshLines.isEmpty())
        assertTrue(decoded.refreshingLines.isEmpty())

        val state = UsageState(
            snapshot = snapshot("010-11**-11**", "티플러스"),
            status = SyncStatus.OK,
            lines = lines,
            selectedEntrId = "E1",
            lineSnapshots = mapOf("E2" to snapshot("010-22**-22**", "모빙")),
            widgetLines = mapOf(7 to "E2", 8 to "E1"),
            widgetRefreshLines = mapOf(7 to setOf("E1", "E2")),
            refreshingLines = setOf("E2"),
        )
        assertEquals(state, UsageStateJson.decode(UsageStateJson.encode(state)))
    }

    @Test
    fun `새로고침 대상은 체크한 회선들, 없으면 표시 회선, 둘 다 없으면 전체`() {
        val state = UsageState(
            lines = lines,
            widgetLines = mapOf(7 to "E1", 8 to "E2"),
            widgetRefreshLines = mapOf(7 to setOf("E1", "E3")),
        )
        // 체크한 회선이 있으면 표시 회선과 상관없이 그 회선들만 받는다
        assertEquals(setOf("E1", "E3"), state.refreshTargetsForWidget(7))
        // 체크가 없는 위젯은 표시 회선 하나
        assertEquals(setOf("E2"), state.refreshTargetsForWidget(8))
        // 표시 회선도 없는 위젯은 전체
        assertNull(state.refreshTargetsForWidget(9))
        assertNull(state.refreshTargetsForWidget(null))
        // 체크가 빈 집합이면 표시 회선으로 돌아가고, 공백이 남은 값은 정리해서 돌려준다
        val trimmed = UsageState(
            widgetLines = mapOf(7 to " E1 "),
            widgetRefreshLines = mapOf(7 to setOf(" "), 8 to setOf(" E2 ")),
        )
        assertEquals(setOf("E1"), trimmed.refreshTargetsForWidget(7))
        assertEquals(setOf("E2"), trimmed.refreshTargetsForWidget(8))
    }

    @Test
    fun `체크한 회선을 보여 주는 위젯만 갱신 중을 표시한다`() {
        val now = 1_793_000_000_000L
        val state = UsageState(
            status = SyncStatus.OK,
            refreshingSince = now - 1_000,
            refreshingLines = setOf("E1"),
            lines = lines,
            selectedEntrId = "E3",
            widgetLines = mapOf(7 to "E1", 8 to "E2"),
        )
        assertTrue("그 회선을 보여 주는 위젯은 갱신 중", state.isWidgetRefreshing(7, now))
        assertFalse("다른 회선을 보여 주는 위젯은 가만히 둔다", state.isWidgetRefreshing(8, now))
        assertFalse("앱에서 고른 회선도 아니면 표시하지 않는다", state.isWidgetRefreshing(null, now))

        // 앱에서 고른 회선을 따라가는 위젯은 앱 회선이 갱신 중이면 표시한다
        val following = state.copy(refreshingLines = setOf("E3"))
        assertTrue(following.isWidgetRefreshing(9, now))
        assertFalse(following.isWidgetRefreshing(7, now))

        // 전체 갱신(빈 집합)은 모든 위젯이 표시한다
        val all = state.copy(refreshingLines = emptySet())
        assertTrue(all.isWidgetRefreshing(7, now))
        assertTrue(all.isWidgetRefreshing(9, now))
        assertTrue(all.isWidgetRefreshing(null, now))

        // 표시 시간이 지나거나(안전 장치) 표시가 없으면 그만 보여 준다
        assertFalse(all.isWidgetRefreshing(7, now + 3 * 60_000))
        assertFalse(state.copy(refreshingSince = null).isWidgetRefreshing(7, now))
    }
}
