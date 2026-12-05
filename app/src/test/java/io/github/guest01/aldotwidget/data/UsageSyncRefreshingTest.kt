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
        /** 전체 조회(fetchUsage)를 부른 횟수. 위젯 회선만 받을 때는 0이어야 한다 */
        var fullFetches = 0
        /** 회선 하나씩 받은 순서 (entrId) */
        val fetchedLines = mutableListOf<String>()

        override suspend fun fetchUsage(selectedEntrId: String?): UsageFetch {
            fullFetches++
            return UsageFetch(snapshot, lines, lines.first().entrId)
        }

        override suspend fun fetchUsageForLine(line: UsageLine): UsageSnapshot {
            fetchedLines += line.entrId
            return onLine(line)
        }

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
        enqueue: (Set<String>?) -> Unit = {},
    ): UsageSync {        val context = RuntimeEnvironment.getApplication()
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
            enqueueRefresh = enqueue,
            online = { true },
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

    @Test
    fun `위젯 새로고침은 체크한 회선만 받고 전체 조회는 하지 않는다`() {
        // 회선 목록 API + 앱 선택 회선을 다시 받지 않고, 체크한 두 회선만 한 번씩 조회한다
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                lines = lines,
                selectedEntrId = "E1",
                widgetLines = mapOf(1 to "E2"),
                widgetRefreshLines = mapOf(1 to setOf("E2")),
            )
        )
        val gateway = FakeGateway(lines, snapshot()) { line ->
            snapshot(line.phoneMasked, used = 7_000)
        }
        var redraws = 0
        val sync = syncWith(store, gateway, { redraws++ })

        val status = runBlocking { sync.workerRefresh(fromBackground = false, targetEntrIds = listOf("E2")) }

        assertEquals(SyncStatus.OK, status)
        assertEquals("전체 조회를 하면 체크한 회선만 받는 의미가 없다", 0, gateway.fullFetches)
        assertEquals(listOf("E2"), gateway.fetchedLines)
        assertNotNull(store.current.lineSnapshot("E2"))
        assertEquals("E1의 앱 스냅샷은 다른 회선이므로 그대로", snapshot("010-11**-11**"), store.current.snapshot)
        assertNull(store.current.refreshingSince)
        assertTrue(store.current.refreshingLines.isEmpty())
        assertTrue(redraws >= 1)
    }

    @Test
    fun `체크한 회선에 앱에서 보던 회선이 있으면 앱 화면 값도 바뀐다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot("010-11**-11**", used = 1_000),
                status = SyncStatus.OK,
                lines = lines,
                selectedEntrId = "E1",
                widgetRefreshLines = mapOf(1 to setOf("E1")),
            )
        )
        val fresh = snapshot("010-11**-11**", used = 9_000)
        val gateway = FakeGateway(lines, snapshot()) { fresh }
        val sync = syncWith(store, gateway, { })

        runBlocking { sync.workerRefresh(fromBackground = false, targetEntrIds = listOf("E1")) }

        assertEquals("앱 화면이 보던 회선이면 그 값도 새로 받은 값으로", fresh, store.current.snapshot)
        assertEquals(fresh, store.current.lineSnapshot("E1"))
    }

    @Test
    fun `회선 목록을 아직 받지 못했으면 체크한 회선 대신 전체 갱신을 한다`() {
        // 로그인 직후처럼 lines가 비어 있으면 entrId만으로 조회할 수 없다: 목록까지 받아야 한다
        val store = MemoryStore(UsageState(status = SyncStatus.NEVER, refreshingSince = 5_000L))
        val gateway = FakeGateway(lines, snapshot()) { snapshot() }
        val sync = syncWith(store, gateway, { })

        val status = runBlocking { sync.workerRefresh(fromBackground = false, targetEntrIds = listOf("E2")) }

        assertEquals(SyncStatus.OK, status)
        assertEquals(1, gateway.fullFetches)
        assertEquals(SyncStatus.OK, store.current.status)
        assertNull(store.current.refreshingSince)
    }

    @Test
    fun `위젯 버튼은 체크한 회선을 작업에 넘기고 그 회선만 갱신 중으로 표시한다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                lines = lines,
                selectedEntrId = "E1",
                widgetLines = mapOf(1 to "E1", 2 to "E2"),
                widgetRefreshLines = mapOf(1 to setOf("E1", "E2")),
            )
        )
        val gateway = FakeGateway(lines, snapshot())
        val enqueued = mutableListOf<Set<String>?>()
        val sync = syncWith(store, gateway, { }, enqueue = { enqueued += it })

        val accepted = runBlocking { sync.requestWidgetRefresh(1) }

        assertTrue(accepted)
        assertEquals(listOf<Set<String>?>(setOf("E1", "E2")), enqueued)
        assertNotNull(store.current.refreshingSince)
        assertEquals("그 위젯에서 체크한 회선만 갱신 중", setOf("E1", "E2"), store.current.refreshingLines)
        // 2번 위젯은 E2를 보여 주므로 갱신 중이다 (대상에 들어 있다)
        assertTrue(store.current.isWidgetRefreshing(2, System.currentTimeMillis()))
    }

    @Test
    fun `통신사 이름이 빈 응답으로 갱신해도 저장된 통신사 이름을 유지한다`() {
        // 알닷 회선 목록이 통신사 이름(mvnopPtnNm)을 빈 값으로 보내면, 그대로 저장할 때 위젯 제목이
        // 통신사 이름 대신 요금제 이름으로 바뀐다. 이미 알아 둔 이름을 지켜야 한다 (v1.3.2)
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                lines = lines,
                selectedEntrId = "E1",
            )
        )
        val gateway = FakeGateway(
            lines = lines.map { it.copy(carrierName = null) },
            snapshot = snapshot().copy(partnerName = null),
        )
        val sync = syncWith(store, gateway, { })

        val status = runBlocking { sync.refresh() }

        assertEquals(SyncStatus.OK, status)
        assertEquals("위젯 제목이 요금제 이름으로 바뀌지 않게 통신사 이름을 지켜야 한다", "티플러스", store.current.snapshot?.partnerName)
        assertEquals(listOf("티플러스", "모빙"), store.current.lines.map { it.carrierName })
    }

    @Test
    fun `위젯 회선을 통신사 이름 없이 받아도 예전 이름을 유지한다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                lines = lines,
                selectedEntrId = "E1",
                lineSnapshots = mapOf("E2" to snapshot("010-22**-22**", used = 2_000).copy(partnerName = "모빙")),
                widgetLines = mapOf(1 to "E2"),
            )
        )
        val gateway = FakeGateway(lines, snapshot().copy(partnerName = null)) { line ->
            snapshot(line.phoneMasked, used = 7_000).copy(partnerName = null)
        }
        val sync = syncWith(store, gateway, { })

        runBlocking { sync.refresh() }

        assertEquals("모빙", store.current.lineSnapshot("E2")?.partnerName)
        assertEquals(7_000L, store.current.lineSnapshot("E2")?.data?.used)
    }

    @Test
    fun `체크한 회선만 갱신할 때도 통신사 이름을 유지한다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                lines = lines,
                selectedEntrId = "E1",
                lineSnapshots = mapOf("E2" to snapshot("010-22**-22**", used = 2_000).copy(partnerName = "모빙")),
                widgetRefreshLines = mapOf(1 to setOf("E1", "E2")),
            )
        )
        val gateway = FakeGateway(lines, snapshot()) { line ->
            snapshot(line.phoneMasked, used = 7_000).copy(partnerName = null)
        }
        val sync = syncWith(store, gateway, { })

        runBlocking { sync.workerRefresh(fromBackground = false, targetEntrIds = listOf("E1", "E2")) }

        // 앱에서 보던 회선(E1)과 위젯 회선(E2) 모두 예전 통신사 이름을 지킨다
        assertEquals("티플러스", store.current.snapshot?.partnerName)
        assertEquals("모빙", store.current.lineSnapshot("E2")?.partnerName)
    }

    @Test
    fun `체크도 표시 회선도 없는 위젯은 전체 갱신을 건다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot(),
                status = SyncStatus.OK,
                lines = lines,
                selectedEntrId = "E1",
            )
        )
        val gateway = FakeGateway(lines, snapshot())
        val enqueued = mutableListOf<Set<String>?>()
        val sync = syncWith(store, gateway, { }, enqueue = { enqueued += it })

        runBlocking { sync.requestWidgetRefresh(9) }

        assertEquals(listOf<Set<String>?>(null), enqueued)
        assertTrue("전체 갱신은 예전처럼 모든 위젯이 갱신 중", store.current.refreshingLines.isEmpty())
    }
}
