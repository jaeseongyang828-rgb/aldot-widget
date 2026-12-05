package io.github.guest01.aldotwidget.data

import io.github.guest01.aldotwidget.work.RefreshScheduling
import io.github.guest01.aldotwidget.work.SessionKeepAlive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant

/**
 * "갱신 중" 표시가 남아 위젯이 멈추지 않는지 (v1.2.1).
 *
 * 위젯 버튼의 갱신은 RefreshWorker에 맡기는데, 그 작업이 이미 돌고 있으면 KEEP이 새 작업을 만들지 않고
 * 기존 작업에 합친다. 그때 합쳐진 요청이 건 표시까지 작업이 끝날 때 지우는지, 위젯 회선을 받다가
 * 예외·취소로 끝나도 표시를 지우고 위젯을 다시 그리는지 확인한다.
 *
 * 안드로이드 클래스(Log, AlarmManager, 알림)를 쓰므로 Robolectric에서 돌린다. 조회·저장소·설정·스케줄러는
 * 가짜로 바꿔 끼우고, 위젯 다시 그리기는 부른 횟수만 센다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UsageSyncRefreshingTest {

    private fun snapshot(phone: String? = "010-11**-11**", used: Long = 1_000) = UsageSnapshot(
        phoneMasked = phone,
        partnerName = "티플러스",
        planName = "요금제",
        periodStart = "2026.12.01",
        periodEnd = "2026.12.31",
        remainDays = 26,
        data = Quota(total = 10_000, used = used),
        voice = Quota(total = 100, used = 1),
        sms = Quota(total = 100, used = 1),
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    private val lines = listOf(
        UsageLine(entrId = "E1", xuserId = "X1", phoneMasked = "010-11**-11**", carrierName = "티플러스"),
        UsageLine(entrId = "E2", xuserId = "X2", phoneMasked = "010-22**-22**", carrierName = "모빙"),
    )

    /** 메모리에만 두는 상태 저장소 */
    private class MemoryStore(initial: UsageState) : UsageStateStore {
        private val flow = MutableStateFlow(initial)
        override val state: Flow<UsageState> get() = flow
        override suspend fun update(transform: (UsageState) -> UsageState) {
            flow.value = transform(flow.value)
        }

        val current: UsageState get() = flow.value
    }

    /** 정해 둔 대로 답하는 조회. [onLine]은 위젯에 지정된 회선을 받을 때 불린다 */
    private class FakeGateway(
        private val lines: List<UsageLine>,
        private val snapshot: UsageSnapshot,
        var onLine: suspend (UsageLine) -> UsageSnapshot = { throw IOException("not set") },
    ) : UsageGateway {
        override suspend fun fetchUsage(selectedEntrId: String?): UsageFetch =
            UsageFetch(snapshot, lines, lines.first().entrId)

        override suspend fun fetchUsageForLine(line: UsageLine): UsageSnapshot = onLine(line)

        override suspend fun extendSession() = Unit
    }

    private class FakeSettings(private val extendedAt: Long) : SyncSettings {
        override suspend fun demoMode(): Boolean = false
        override suspend fun sessionExtendedAt(): Long = extendedAt
        override suspend fun setSessionExtendedAt(epochMillis: Long) = Unit
    }

    private class FakeScheduler : RefreshScheduling {
        override suspend fun ensureScheduled() = Unit
        override fun cancel() = Unit
    }

    private fun syncWith(
        store: UsageStateStore,
        gateway: UsageGateway,
        redraw: () -> Unit,
        extendAt: Long = System.currentTimeMillis(),
    ): UsageSync {
        val context = RuntimeEnvironment.getApplication()
        return UsageSync(
            context = context,
            repository = gateway,
            store = store,
            settings = FakeSettings(extendAt),
            scheduler = FakeScheduler(),
            keepAlive = SessionKeepAlive(context),
            notifier = Notifier(context),
            refreshLog = RefreshLog(context),
            widgetUpdater = { redraw() },
        )
    }

    @Test
    fun `위젯 회선을 받다가 취소돼도 갱신 중 표시를 지우고 위젯을 다시 그린다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                refreshingSince = 1_000L,
                lines = lines,
                selectedEntrId = "E1",
                widgetLines = mapOf(1 to "E2"),
            )
        )
        val gateway = FakeGateway(lines, snapshot()) {
            // 위젯 두 번째 회선을 받는 도중에 화면이 닫히거나 시스템이 작업을 멈춘 경우
            throw CancellationException("stopped")
        }
        var redraws = 0
        val sync = syncWith(store, gateway, { redraws++ })

        runCatching { runBlocking { sync.refresh() } }

        assertNull("갱신 중 표시가 남으면 위젯이 멈춘 것처럼 보인다", store.current.refreshingSince)
        assertTrue("finally에서 위젯을 다시 그려야 화면도 바뀐다", redraws >= 1)
    }

    @Test
    fun `위젯 회선을 받다가 취소 예외가 나도 표시를 지운다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                refreshingSince = 1_000L,
                lines = lines,
                selectedEntrId = "E1",
                widgetLines = mapOf(1 to "E2"),
            )
        )
        val gateway = FakeGateway(lines, snapshot()) { throw CancellationException("stopped") }
        val sync = syncWith(store, gateway, { })

        runCatching { runBlocking { sync.selectLine("E2") } }

        assertNull(store.current.refreshingSince)
    }

    @Test
    fun `이미 도는 작업에 합쳐진 새로고침의 표시도 작업이 끝날 때 지운다`() {
        // 작업이 시작될 때는 표시가 없었는데(null), 도는 사이 사용자가 위젯 새로고침을 눌러 표시가 생긴 경우.
        // refreshLocked는 자기가 시작할 때의 표시(null)만 지우므로, 작업이 끝나며 한 번 더 지워야 한다
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                lines = lines,
                selectedEntrId = "E1",
                widgetLines = mapOf(1 to "E2"),
            )
        )
        val gateway = FakeGateway(lines, snapshot()) {
            store.update { state -> state.copy(refreshingSince = 5_000L) }
            snapshot("010-22**-22**", used = 7_000)
        }
        var redraws = 0
        val sync = syncWith(store, gateway, { redraws++ })

        val status = runBlocking { sync.workerRefresh(fromBackground = false) }

        assertEquals(SyncStatus.OK, status)
        assertNull("합쳐진 요청의 표시가 남으면 위젯이 갱신 중에서 멈춘다", store.current.refreshingSince)
        assertNotNull(store.current.lineSnapshot("E2"))
        assertTrue(redraws >= 1)
    }

    @Test
    fun `주기 작업은 사용자가 건 갱신 중 표시를 지우지 않는다`() {
        // 자동 갱신(주기 작업)이 도는 사이 사용자가 건 표시는 그 요청의 작업이 지운다
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                lines = lines,
                selectedEntrId = "E1",
                widgetLines = mapOf(1 to "E2"),
            )
        )
        val gateway = FakeGateway(lines, snapshot()) {
            store.update { state -> state.copy(refreshingSince = 5_000L) }
            snapshot("010-22**-22**", used = 7_000)
        }
        val sync = syncWith(store, gateway, { })

        runBlocking { sync.workerRefresh(fromBackground = true) }

        assertEquals("주기 작업이 남의 표시를 지우면 위젯이 갱신 중을 일찍 놓는다", 5_000L, store.current.refreshingSince)
    }
}
