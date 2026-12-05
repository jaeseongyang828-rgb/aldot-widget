package io.github.guest01.aldotwidget.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

/**
 * 위젯에 지정된 다른 회선들을 이어서 받는 일 (v1.2.0, [WidgetLineSync]).
 * 가짜 조회로 회선 순서·중복 제거·실패 건너뛰기·시간 한도를 확인한다.
 */
class WidgetLineSyncTest {

    private val lines = listOf(
        UsageLine(entrId = "E1", xuserId = "X1", phoneMasked = "010-11**-11**", planName = "요금제 A"),
        UsageLine(entrId = "E2", xuserId = "X2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
        UsageLine(entrId = "E3", xuserId = "X3", phoneMasked = "010-33**-33**", planName = "요금제 C"),
    )

    private fun snapshot(entrId: String) = UsageSnapshot(
        phoneMasked = lines.firstOrNull { it.entrId == entrId }?.phoneMasked,
        partnerName = null,
        planName = lines.firstOrNull { it.entrId == entrId }?.planName,
        periodStart = null,
        periodEnd = null,
        remainDays = null,
        data = Quota(total = 10, used = 1),
        voice = null,
        sms = null,
        fetchedAt = Instant.ofEpochMilli(1_793_000_000_000),
    )

    @Test
    fun `앱에서 고른 회선은 다시 받지 않고 나머지를 받는다`() = runBlocking {
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "E2", 9 to "E1"))
        val requested = mutableListOf<String>()
        val stored = mutableMapOf<String, UsageSnapshot>()
        val count = WidgetLineSync().sync(
            state = state,
            mainEntrId = "E1",
            fetch = { line -> requested += line.entrId; snapshot(line.entrId) },
            onSnapshot = { entrId, snap -> stored[entrId] = snap },
        )
        assertEquals(listOf("E2"), requested)
        assertEquals(1, count)
        assertEquals(setOf("E2"), stored.keys)
    }

    @Test
    fun `같은 회선을 여러 위젯이 지정해도 한 번만 받는다`() = runBlocking {
        val state = UsageState(
            lines = lines,
            widgetLines = mapOf(7 to "E2", 8 to " E2 ", 9 to "E3"),
        )
        val requested = mutableListOf<String>()
        WidgetLineSync().sync(
            state = state,
            mainEntrId = "E1",
            fetch = { line -> requested += line.entrId; snapshot(line.entrId) },
            onSnapshot = { _, _ -> },
        )
        assertEquals(listOf("E2", "E3"), requested)
    }

    @Test
    fun `조회할 회선 줄을 목록에서 찾아 그대로 넘긴다`() = runBlocking {
        // 회선마다 entrId·xuserId로 바로 조회하므로, 목록의 그 줄을 그대로 넘겨야 한다
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "E2"))
        val passed = mutableListOf<UsageLine>()
        WidgetLineSync().sync(
            state = state,
            mainEntrId = null,
            fetch = { line -> passed += line; snapshot(line.entrId) },
            onSnapshot = { _, _ -> },
        )
        assertEquals(listOf("E2"), passed.map { it.entrId })
        assertEquals(listOf("X2"), passed.map { it.xuserId })
        assertEquals(listOf("요금제 B"), passed.map { it.planName })
    }

    @Test
    fun `목록에 없는 회선은 조회하지 않는다`() = runBlocking {
        // entrId·xuserId를 모르면 그 회선을 조회할 방법이 없다. 회선 목록을 새로 받은 다음 갱신에서 채운다
        val state = UsageState(lines = lines, widgetLines = mapOf(7 to "E99"))
        var called = false
        val count = WidgetLineSync().sync(
            state = state,
            mainEntrId = null,
            fetch = { called = true; snapshot("E99") },
            onSnapshot = { _, _ -> },
        )
        assertEquals(0, count)
        assertTrue(!called)
    }

    @Test
    fun `회선 한 개 한도와 전체 한도는 빠른 조회에 맞춰져 있다`() {
        // 알닷은 회선 하나가 요청 한 번이다. 5회선을 돌아도 전체 갱신이 1분을 넘지 않아야 한다
        assertEquals(10_000L, WidgetLineSync.PER_LINE_TIMEOUT_MILLIS)
        assertEquals(45_000L, WidgetLineSync.TOTAL_BUDGET_MILLIS)
    }

    @Test
    fun `한 회선이 실패해도 나머지는 계속 받는다`() = runBlocking {
        val state = UsageState(
            lines = lines,
            widgetLines = mapOf(7 to "E2", 8 to "E3"),
        )
        val stored = mutableMapOf<String, UsageSnapshot>()
        val count = WidgetLineSync().sync(
            state = state,
            mainEntrId = null,
            fetch = { line ->
                if (line.entrId == "E2") throw IOException("boom")
                snapshot(line.entrId)
            },
            onSnapshot = { entrId, snap -> stored[entrId] = snap },
        )
        assertEquals(1, count)
        assertEquals(setOf("E3"), stored.keys)
    }

    @Test
    fun `전체 시간이 다 되면 남은 회선은 다음 갱신으로 미룬다`() = runBlocking {
        val state = UsageState(
            lines = lines,
            widgetLines = mapOf(7 to "E2", 8 to "E3"),
        )
        var now = 0L
        // 회선 한 개에 45초를 쓰는 것처럼 시계를 돌린다 (전체 한도 40초를 한 번에 넘긴다)
        val sync = WidgetLineSync(perLineTimeoutMillis = 20_000, totalBudgetMillis = 40_000, now = { now })
        val requested = mutableListOf<String>()
        val count = sync.sync(
            state = state,
            mainEntrId = null,
            fetch = { line -> now += 45_000; requested += line.entrId; snapshot(line.entrId) },
            onSnapshot = { _, _ -> },
        )
        assertEquals(1, count)
        assertEquals(listOf("E2"), requested)
    }

    @Test
    fun `지정된 회선이 없으면 조회하지 않는다`() = runBlocking {
        var called = false
        val count = WidgetLineSync().sync(
            state = UsageState(lines = lines),
            mainEntrId = null,
            fetch = { called = true; snapshot("E1") },
            onSnapshot = { _, _ -> },
        )
        assertEquals(0, count)
        assertTrue(!called)
    }

    @Test
    fun `받아야 할 회선 목록은 위젯 번호 순서이고 앱 회선은 뺀다`() {
        val state = UsageState(
            lines = lines,
            widgetLines = mapOf(9 to "E3", 7 to "E2", 8 to "E2"),
        )
        assertEquals(listOf("E2", "E3"), pendingEntrIds(state, "E1"))
        // 앱 회선을 모르면 위젯에 지정된 회선을 모두 받는다 (같은 회선은 한 번만)
        assertEquals(listOf("E2", "E3"), pendingEntrIds(state, null))

        // 앱에서 보고 있는 회선을 위젯이 지정했으면 그 위젯은 이미 받은 값을 그대로 쓴다
        val alsoPinned = state.copy(widgetLines = state.widgetLines + (10 to "E1"))
        // 위젯 번호(7, 8, 9, 10) 순서로 돌기 때문에 10번 위젯의 회선이 맨 뒤에 온다
        assertEquals(listOf("E2", "E3", "E1"), pendingEntrIds(alsoPinned, null))
        assertEquals(listOf("E2", "E3"), pendingEntrIds(alsoPinned, "E1"))
    }
}
