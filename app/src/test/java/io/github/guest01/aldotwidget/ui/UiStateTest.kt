package io.github.guest01.aldotwidget.ui

import io.github.guest01.aldotwidget.data.Quota
import io.github.guest01.aldotwidget.data.SyncStatus
import io.github.guest01.aldotwidget.data.UsageLine
import io.github.guest01.aldotwidget.data.UsageSnapshot
import io.github.guest01.aldotwidget.data.UsageState
import io.github.guest01.aldotwidget.data.UsageStateJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class UiStateTest {

    private val snapshot = UsageSnapshot(
        phoneMasked = "010-12**-34**", partnerName = "티플러스", planName = "요금제",
        periodStart = "2026.10.01", periodEnd = "2026.10.28", remainDays = 3,
        data = Quota(3044253, 2192504), voice = Quota(3484, 297), sms = Quota(59, 0),
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    @Test
    fun `로그인 직후 첫 조회 중이면 로딩`() {
        assertEquals(MainUiState.Loading, toUiState(UsageState(), refreshing = true))
    }

    @Test
    fun `한 번도 조회한 적이 없으면 바로 로그인(첫 실행) 화면`() {
        assertEquals(MainUiState.NeedLogin, toUiState(UsageState(), refreshing = false))
    }

    @Test
    fun `저장된 값이 있으면 새로고침 중에도 바로 보여 준다`() {
        val ui = toUiState(UsageState(snapshot, SyncStatus.OK), refreshing = true)
        assertEquals(MainUiState.Ready(snapshot, refreshing = true), ui)
    }

    @Test
    fun `갱신이 실패해도 이전 값과 오류를 함께 보여 준다`() {
        val ui = toUiState(UsageState(snapshot, SyncStatus.ERROR, "timeout"), refreshing = false)
        assertEquals(MainUiState.Ready(snapshot, error = "timeout"), ui)
    }

    @Test
    fun `저장된 값 없이 실패하면 오류 화면`() {
        val ui = toUiState(UsageState(status = SyncStatus.ERROR, errorMessage = "timeout"), refreshing = false)
        assertEquals(MainUiState.Failed("timeout"), ui)
    }

    @Test
    fun `로그인이 필요하면 로그인 화면, 로그인 직후 조회 중이면 로딩`() {
        val needLogin = UsageState(snapshot, SyncStatus.NEED_LOGIN)
        assertEquals(MainUiState.NeedLogin, toUiState(needLogin, refreshing = false))
        assertEquals(MainUiState.Loading, toUiState(needLogin, refreshing = true))
    }

    @Test
    fun `저장 형식(JSON)으로 바꿨다가 되돌려도 같은 값`() {
        val state = UsageState(snapshot, SyncStatus.ERROR, "timeout")
        val json = UsageStateJson.encode(state)
        assertTrue(json.contains("\"fetchedAt\":1793000000000"))
        assertEquals(state, UsageStateJson.decode(json))
    }

    private val lines = listOf(
        UsageLine("E1", "X1", phoneMasked = "010-11**-11**", carrierName = "알뜰폰", planName = "요금제 A"),
        UsageLine("E2", "X2", phoneMasked = "010-22**-22**", carrierName = "알뜰폰", planName = "요금제 B"),
    )

    @Test
    fun `회선 목록과 고른 회선을 화면 상태로 넘긴다`() {
        val stored = UsageState(snapshot, SyncStatus.OK, lines = lines, selectedEntrId = "E2")
        val ui = toUiState(stored, refreshing = false)
        // server 대표회선 표시가 없으면 첫 회선(E1)이 대표회선이다 (v1.4.5)
        assertEquals(MainUiState.Ready(snapshot, lines = lines, selectedEntrId = "E2", primaryEntrId = "E1"), ui)
        assertEquals("E2", (ui as MainUiState.Ready).selectedEntrId)
    }

    @Test
    fun `대표회선은 끌어 바꾼 순서가 아니라 서버가 준 목록에서 찾아 넘긴다`() {
        // 사용자가 목록을 E2, E1 순서로 끌어 놓았고, 서버는 E2를 대표회선으로 알렸다
        val flagged = listOf(lines[0], lines[1].copy(primary = true))
        val stored = UsageState(
            snapshot, SyncStatus.OK,
            lines = flagged,
            selectedEntrId = "E1",
            lineOrder = listOf("E2", "E1"),
        )
        val ui = toUiState(stored, refreshing = false) as MainUiState.Ready
        assertEquals(listOf("E2", "E1"), ui.lines.map { it.entrId })
        assertEquals("E2", ui.primaryEntrId)
    }

    @Test
    fun `고른 회선이 목록에서 사라졌으면 첫 회선을 보여 준다`() {
        val stored = UsageState(snapshot, SyncStatus.OK, lines = lines, selectedEntrId = "GONE")
        val ui = toUiState(stored, refreshing = false) as MainUiState.Ready
        assertEquals("E1", ui.selectedEntrId)
        assertEquals("E1", stored.activeLine?.entrId)
    }

    @Test
    fun `회선 목록도 저장 형식으로 바꿨다가 되돌려도 같은 값`() {
        val state = UsageState(snapshot, SyncStatus.OK, lines = lines, selectedEntrId = "E2")
        assertEquals(state, UsageStateJson.decode(UsageStateJson.encode(state)))
    }

    @Test
    fun `회선 목록이 없던 예전 저장값도 읽는다`() {
        val json = UsageStateJson.encode(UsageState(snapshot, SyncStatus.OK))
        val state = UsageStateJson.decode(json)
        assertEquals(emptyList<UsageLine>(), state.lines)
        assertNull(state.selectedEntrId)
    }
}
