package io.github.guest01.aldotwidget.data

import io.github.guest01.aldotwidget.work.RefreshScheduling
import io.github.guest01.aldotwidget.work.SessionKeepAlive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant

/**
 * 통신사에서 대표회선을 바꾼 뒤 앱에서 새로고침하면 화면이 새 대표회선으로 따라가는지 (v1.4.2).
 *
 * 앱은 마지막 조회에서 알게 된 대표회선(lastPrimaryKey)을 기억해 두었다가, 다음 조회에서 대표회선이
 * 달라졌으면 보던 회선에 머물지 않고 새 대표회선의 사용량을 받아 화면을 바꾼다. 앱에서 회선을 직접
 * 고른 조회(selectLine)는 그 회선을 그대로 두고 대표회선만 기록한다. 안드로이드 클래스(Log, 알림)를
 * 쓰므로 Robolectric에서 돌린다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PrimaryFollowTest {

    private fun snapshot(phone: String, used: Long) = UsageSnapshot(
        phoneMasked = phone,
        partnerName = "티플러스",
        planName = "요금제 $phone",
        periodStart = "2026.12.01",
        periodEnd = "2026.12.31",
        remainDays = 23,
        data = Quota(total = 10_000, used = used),
        voice = Quota(total = 100, used = 1),
        sms = Quota(total = 100, used = 1),
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    private fun line(id: String, phone: String, primary: Boolean = false) =
        UsageLine(entrId = id, xuserId = "X$id", phoneMasked = phone, carrierName = "티플러스", primary = primary)

    private val e1 = line("E1", "010-11**-11**")
    private val e2 = line("E2", "010-22**-22**")
    private val e3 = line("E3", "010-33**-33**")

    /** 메모리에만 두는 상태 저장소 */
    private class MemoryStore(initial: UsageState) : UsageStateStore {
        private val flow = MutableStateFlow(initial)
        override val state: Flow<UsageState> get() = flow
        override suspend fun update(transform: (UsageState) -> UsageState) {
            flow.value = transform(flow.value)
        }

        val current: UsageState get() = flow.value
    }

    /**
     * 회선 목록과 회선별 사용량을 정해 둔 대로 답하는 조회.
     * [fetchUsage]는 고른 회선의 값과 지금 회선 목록을 돌려주고, [fetchUsageForLine]은 그 회선 값만 돌려준다.
     */
    private class FakeGateway(
        var lines: List<UsageLine>,
        private val snapshots: Map<String, UsageSnapshot>,
    ) : UsageGateway {
        /** 회선 하나씩 받은 순서 (대표회선을 따라갈 때만 불려야 한다) */
        val fetchedLines = mutableListOf<String>()

        /** 이 회선을 받을 때 낼 오류 (네트워크 오류 등) */
        var failFor: String? = null

        override suspend fun fetchUsage(selectedEntrId: String?): UsageFetch {
            val line = lines.firstOrNull { it.entrId == selectedEntrId } ?: lines.first()
            return UsageFetch(snapshots.getValue(line.entrId), lines, line.entrId)
        }

        override suspend fun fetchUsageForLine(line: UsageLine): UsageSnapshot {
            fetchedLines += line.entrId
            if (failFor == line.entrId) throw IOException("network down")
            return snapshots.getValue(line.entrId)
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

    private fun syncWith(store: UsageStateStore, gateway: UsageGateway): UsageSync {
        val context = RuntimeEnvironment.getApplication()
        return UsageSync(
            context = context,
            repository = gateway,
            store = store,
            settings = FakeSettings(System.currentTimeMillis()),
            scheduler = FakeScheduler(),
            keepAlive = SessionKeepAlive(context),
            notifier = Notifier(context),
            refreshLog = RefreshLog(context),
            widgetUpdater = {},
            enqueueRefresh = {},
            online = { true },
        )
    }

    @Test
    fun `대표회선이 바뀌면 새로고침이 새 대표회선으로 따라간다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot("010-11**-11**", 100),
                status = SyncStatus.OK,
                lines = listOf(e1, e2),
                selectedEntrId = "E1",
                lastPrimaryKey = "E1",
            )
        )
        // 통신사 사이트에서 대표회선을 E1 → E2로 바꿨다
        val gateway = FakeGateway(
            lines = listOf(e1, e2.copy(primary = true)),
            snapshots = mapOf(
                "E1" to snapshot("010-11**-11**", 200),
                "E2" to snapshot("010-22**-22**", 300),
            ),
        )
        val sync = syncWith(store, gateway)

        assertEquals(SyncStatus.OK, runBlocking { sync.refresh() })

        val state = store.current
        assertEquals(listOf("E2"), gateway.fetchedLines)
        assertEquals("E2", state.selectedEntrId)
        assertEquals("010-22**-22**", state.snapshot?.phoneMasked)
        assertEquals("E2", state.lastPrimaryKey)
    }

    @Test
    fun `처음 알아낸 대표회선은 기록만 하고 보던 회선을 그대로 둔다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot("010-33**-33**", 100),
                status = SyncStatus.OK,
                lines = listOf(e1, e2, e3),
                selectedEntrId = "E3",
                // 업데이트 직후: 아직 대표회선을 기억하지 못했다
                lastPrimaryKey = null,
            )
        )
        val gateway = FakeGateway(
            lines = listOf(e1.copy(primary = true), e2, e3),
            snapshots = mapOf(
                "E1" to snapshot("010-11**-11**", 200),
                "E3" to snapshot("010-33**-33**", 400),
            ),
        )
        val sync = syncWith(store, gateway)

        runBlocking { sync.refresh() }

        val state = store.current
        assertEquals(emptyList<String>(), gateway.fetchedLines)
        assertEquals("E3", state.selectedEntrId)
        assertEquals("E1", state.lastPrimaryKey)
    }

    @Test
    fun `앱에서 회선을 직접 골랐으면 따라가지 않고 대표회선만 기록한다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot("010-11**-11**", 100),
                status = SyncStatus.OK,
                lines = listOf(e1, e2, e3),
                selectedEntrId = "E1",
                lastPrimaryKey = "E1",
            )
        )
        val gateway = FakeGateway(
            lines = listOf(e1, e2.copy(primary = true), e3),
            snapshots = mapOf(
                "E2" to snapshot("010-22**-22**", 300),
                "E3" to snapshot("010-33**-33**", 400),
            ),
        )
        val sync = syncWith(store, gateway)

        runBlocking { sync.selectLine("E3") }

        val state = store.current
        assertEquals(emptyList<String>(), gateway.fetchedLines)
        assertEquals("E3", state.selectedEntrId)
        assertEquals("010-33**-33**", state.snapshot?.phoneMasked)
        assertEquals("E2", state.lastPrimaryKey)
    }

    @Test
    fun `새 대표회선을 받지 못하면 보던 회선을 그대로 두고 다음 새로고침에서 다시 따라간다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot("010-11**-11**", 100),
                status = SyncStatus.OK,
                lines = listOf(e1, e2),
                selectedEntrId = "E1",
                lastPrimaryKey = "E1",
            )
        )
        val gateway = FakeGateway(
            lines = listOf(e1, e2.copy(primary = true)),
            snapshots = mapOf(
                "E1" to snapshot("010-11**-11**", 200),
                "E2" to snapshot("010-22**-22**", 300),
            ),
        )
        gateway.failFor = "E2"
        val sync = syncWith(store, gateway)

        // 이번 조회는 실패해도 보던 회선 값은 새로 받았으므로 오류로 만들지 않는다
        assertEquals(SyncStatus.OK, runBlocking { sync.refresh() })
        assertEquals("E1", store.current.selectedEntrId)
        assertEquals("E1", store.current.lastPrimaryKey)
        assertEquals("010-11**-11**", store.current.snapshot?.phoneMasked)

        // 다음 새로고침에서는 다시 대표회선을 따라간다
        gateway.failFor = null
        runBlocking { sync.refresh() }
        assertEquals("E2", store.current.selectedEntrId)
        assertEquals("E2", store.current.lastPrimaryKey)
        assertTrue("E2" in gateway.fetchedLines)
    }

    @Test
    fun `대표회선이 그대로면 회선을 다시 받지 않는다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot("010-11**-11**", 100),
                status = SyncStatus.OK,
                lines = listOf(e1.copy(primary = true), e2),
                selectedEntrId = "E1",
                lastPrimaryKey = "E1",
            )
        )
        val gateway = FakeGateway(
            lines = listOf(e1.copy(primary = true), e2),
            snapshots = mapOf(
                "E1" to snapshot("010-11**-11**", 200),
                "E2" to snapshot("010-22**-22**", 300),
            ),
        )
        val sync = syncWith(store, gateway)

        runBlocking { sync.refresh() }

        assertEquals(emptyList<String>(), gateway.fetchedLines)
        assertEquals("E1", store.current.selectedEntrId)
    }

    @Test
    fun `이미 그 회선을 보고 있으면 다시 받지 않고 대표회선 키만 새로 적는다`() {
        val store = MemoryStore(
            UsageState(
                snapshot = snapshot("010-22**-22**", 100),
                status = SyncStatus.OK,
                lines = listOf(e1, e2.copy(primary = true)),
                selectedEntrId = "E2",
                lastPrimaryKey = "E1",
            )
        )
        val gateway = FakeGateway(
            lines = listOf(e1, e2.copy(primary = true)),
            snapshots = mapOf(
                "E1" to snapshot("010-11**-11**", 200),
                "E2" to snapshot("010-22**-22**", 300),
            ),
        )
        val sync = syncWith(store, gateway)

        runBlocking { sync.refresh() }

        assertEquals(emptyList<String>(), gateway.fetchedLines)
        assertEquals("E2", store.current.selectedEntrId)
        assertEquals("E2", store.current.lastPrimaryKey)
    }
}
