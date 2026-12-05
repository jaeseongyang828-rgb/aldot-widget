package io.github.guest01.aldotwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * 위젯을 눌러 앱을 열 때 그 위젯의 회선으로 화면을 바꾸는 규칙 (v1.2.2).
 * 이미 받아 둔 사용량이 있으면 네트워크를 기다리지 않고 그 값으로 바꾼다.
 */
class WidgetOpenLineTest {

    private fun snapshot(phone: String?, plan: String = "요금제", used: Long = 1_000) = UsageSnapshot(
        phoneMasked = phone,
        partnerName = "티플러스",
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
        UsageLine(entrId = "E1", xuserId = "X1", phoneMasked = "010-11**-11**", planName = "요금제 A"),
        UsageLine(entrId = "E2", xuserId = "X2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
        UsageLine(entrId = "E3", xuserId = "X3", phoneMasked = "010-33**-33**", planName = "요금제 C"),
    )

    private val mainSnapshot = snapshot("010-11**-11**")
    private val otherSnapshot = snapshot("010-22**-22**", plan = "요금제 B", used = 5_000)

    /** 앱은 1번 회선을 보고 있고, 위젯이 지정한 2번 회선의 사용량도 받아 둔 상태 */
    private val state = UsageState(
        snapshot = mainSnapshot,
        status = SyncStatus.OK,
        lines = lines,
        selectedEntrId = "E1",
        lineSnapshots = mapOf("E2" to otherSnapshot),
    )

    @Test
    fun `받아 둔 값이 있으면 그 회선과 사용량으로 바로 바꾼다`() {
        val opened = state.showingLine("E2")!!
        assertEquals("E2", opened.selectedEntrId)
        assertEquals(otherSnapshot, opened.snapshot)
        // 조회 결과가 아니므로 받은 시각은 그대로다
        assertEquals(otherSnapshot.fetchedAt, opened.snapshot?.fetchedAt)
    }

    @Test
    fun `회선 식별자의 공백이 달라도 같은 회선으로 찾는다`() {
        val opened = state.showingLine(" E2 ")!!
        assertEquals("E2", opened.selectedEntrId)
        assertEquals(otherSnapshot, opened.snapshot)
    }

    @Test
    fun `앱에서 고른 회선이면 따로 받아 둔 값이 없어도 그 값으로 바꾼다`() {
        val opened = state.showingLine("E1")!!
        assertEquals("E1", opened.selectedEntrId)
        assertEquals(mainSnapshot, opened.snapshot)
    }

    @Test
    fun `지금 보여 주는 값이 그 회선 것이면 그것을 먼저 쓴다`() {
        // 위젯이 그릴 값을 고르는 순서(snapshotForWidget)와 같다: 화면 값이 그 회선이면 그 값이 가장 새롭다
        val fresher = mainSnapshot.copy(fetchedAt = Instant.ofEpochMilli(1_794_000_000_000))
        val opened = state.copy(snapshot = fresher, lineSnapshots = mapOf("E1" to mainSnapshot))
            .showingLine("E1")!!
        assertEquals(fresher, opened.snapshot)
    }

    @Test
    fun `받아 둔 값이 없는 회선은 바꾸지 않는다`() {
        assertNull(state.showingLine("E3"))
    }

    @Test
    fun `회선이 없으면 아무것도 바꾸지 않는다`() {
        assertNull(state.showingLine(null))
        assertNull(state.showingLine("   "))
    }

    @Test
    fun `회선 목록에 없는 회선이라도 받아 둔 값이 있으면 그 값을 보여 준다`() {
        // 목록에서 사라졌으면 고른 회선은 바뀔 수 없으니 그대로 두고, 사용량만 그 회선 값으로 바꾼다
        val cached = state.copy(lines = emptyList())
        val opened = cached.showingLine("E2")!!
        assertEquals(otherSnapshot, opened.snapshot)
        assertEquals("E1", opened.selectedEntrId)
    }

    @Test
    fun `다른 상태는 그대로 두고 고른 회선과 사용량만 바꾼다`() {
        val opened = state.copy(status = SyncStatus.ERROR, errorMessage = "timeout")
            .showingLine("E2")!!
        assertEquals(SyncStatus.ERROR, opened.status)
        assertEquals("timeout", opened.errorMessage)
        assertEquals(lines, opened.lines)
        assertEquals(state.lineSnapshots, opened.lineSnapshots)
        assertTrue(opened.widgetLines.isEmpty())
    }
}
