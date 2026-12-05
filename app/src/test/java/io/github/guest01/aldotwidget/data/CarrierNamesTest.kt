package io.github.guest01.aldotwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/**
 * 통신사 이름 보존 (v1.3.2).
 *
 * 알닷이 통신사 이름(mvnopPtnNm)을 빈 값으로 보내도, 이미 저장해 둔 이름을 잃지 않아야
 * 위젯 제목이 통신사 이름 대신 요금제 이름으로 바뀌지 않는다.
 */
class CarrierNamesTest {

    private fun snapshot(
        phone: String? = "010-11**-11**",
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
        UsageLine(entrId = "E1", xuserId = "X1", phoneMasked = "010-11**-11**", carrierName = "티플러스", planName = "요금제 A"),
        UsageLine(entrId = "E2", xuserId = "X2", phoneMasked = "010-22**-22**", carrierName = "모빙", planName = "요금제 B"),
    )

    @Test
    fun `새 회선 정보에 통신사 이름이 없으면 예전 이름을 쓴다`() {
        val previous = lines[1]
        val fetched = UsageLine(entrId = "E2", xuserId = "X2", phoneMasked = "010-22**-22**", carrierName = null)
        assertEquals("모빙", fetched.keepingCarrierName(previous).carrierName)
        // 빈 문자열도 이름이 없는 것으로 본다 (앞뒤 공백만 있는 값 포함)
        assertEquals("모빙", fetched.copy(carrierName = "  ").keepingCarrierName(previous).carrierName)
    }

    @Test
    fun `새 회선 정보에 통신사 이름이 있으면 그 값을 그대로 쓴다`() {
        val fetched = lines[1].copy(carrierName = "프리티")
        assertEquals("프리티", fetched.keepingCarrierName(lines[1]).carrierName)
    }

    @Test
    fun `예전 정보도 이름을 모르면 빈 값 그대로 둔다`() {
        val fetched = UsageLine(entrId = "E2", xuserId = "X2")
        val previous = UsageLine(entrId = "E2", xuserId = "X2", carrierName = " ")
        assertNull(fetched.keepingCarrierName(previous).carrierName)
        assertNull(fetched.keepingCarrierName(null).carrierName)
    }

    @Test
    fun `새 사용량에 통신사 이름이 없으면 예전 사용량의 이름을 쓴다`() {
        val previous = snapshot("010-22**-22**", partner = "모빙")
        assertEquals("모빙", snapshot("010-22**-22**", partner = null).keepingPartnerName(previous).partnerName)
        // 후보가 여럿이면 처음 알고 있는 이름 (앱에서 보던 값 → 그 회선만 받아 둔 값 순서로 넘긴다)
        assertEquals(
            "모빙",
            snapshot(partner = null).keepingPartnerName(snapshot(partner = null), previous).partnerName,
        )
        assertEquals(
            "티플러스",
            snapshot(partner = null).keepingPartnerName(snapshot(partner = "티플러스"), previous).partnerName,
        )
    }

    @Test
    fun `새 사용량에 통신사 이름이 있으면 그 값을 그대로 쓴다`() {
        val previous = snapshot(partner = "모빙")
        assertEquals("프리티", snapshot(partner = "프리티").keepingPartnerName(previous).partnerName)
    }

    @Test
    fun `회선 목록에만 있는 이름으로도 채운다`() {
        assertEquals("모빙", snapshot(partner = null).withPartnerName("모빙").partnerName)
        assertEquals("모빙", snapshot(partner = null).withPartnerName(" 모빙 ").partnerName)
        // 이미 이름이 있으면 그대로 (회선 목록 쪽이 더 최신이라고 덮어쓰지 않는다)
        assertEquals("티플러스", snapshot(partner = "티플러스").withPartnerName("모빙").partnerName)
        // 채울 이름이 없으면 그대로
        assertNull(snapshot(partner = null).withPartnerName("  ").partnerName)
        assertNull(snapshot(partner = null).withPartnerName(null).partnerName)
    }

    @Test
    fun `회선별로 저장할 사용량은 그 회선의 예전 이름으로 채운다`() {
        val state = UsageState(
            snapshot = snapshot("010-11**-11**", partner = "티플러스"),
            lines = lines,
            selectedEntrId = "E1",
            lineSnapshots = mapOf("E2" to snapshot("010-22**-22**", partner = "모빙")),
        )
        // 위젯 회선(E2)의 저장된 사용량에 있던 이름
        assertEquals(
            "모빙",
            state.keepingPartnerName("E2", snapshot("010-22**-22**", partner = null)).partnerName,
        )
        // 앱에서 보던 회선(E1)의 스냅숏에 있던 이름
        assertEquals(
            "티플러스",
            state.keepingPartnerName("E1", snapshot("010-11**-11**", partner = null)).partnerName,
        )
        // 예전 사용량이 전혀 없으면 회선 목록의 이름
        val fresh = UsageState(lines = lines)
        assertEquals("모빙", fresh.keepingPartnerName("E2", snapshot("010-22**-22**", partner = null)).partnerName)
    }
}
