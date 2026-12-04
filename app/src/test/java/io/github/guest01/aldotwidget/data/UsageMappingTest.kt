package io.github.guest01.aldotwidget.data

import io.github.guest01.aldotwidget.data.api.AldotJson
import io.github.guest01.aldotwidget.data.api.RealTimeResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class UsageMappingTest {

    // 2026-10-26 실제 응답에서 식별값만 지운 예시
    private val sample = """
        {"resultCode":"0000","resultMsg":"정상 처리되었습니다.","esimYn":null,
         "firstDay":"2026.10.01","lastDay":"2026.10.26","remainDay":5,
         "useDataList":[{"order":1,"svcTypCd":"PT","svcUnitCd":"U","alloValue":"3044253","useValue":"2192504","itemName":"월 기본 제공 데이터","qos":false}],
         "useVoicList":[{"order":2,"svcTypCd":"VM","svcUnitCd":"M","alloValue":"3484","useValue":"297","itemName":"음성통화"}],
         "useSmsList":[{"order":0,"svcTypCd":"SS","svcUnitCd":"O","alloValue":"59","useValue":"0","itemName":"문자"}],
         "useRingList":null,"overDataValue":null}
    """.trimIndent()

    private val line = UsageLine(entrId = "1", xuserId = "2", phoneMasked = "010-12**-34**", carrierName = "티플러스", planName = "요금제")

    private fun parse(json: String) = AldotJson.decodeFromString<RealTimeResponse>(json).toSnapshot(line, Instant.EPOCH)

    @Test
    fun `실제 응답을 스냅샷으로 바꾼다`() {
        val snapshot = parse(sample)

        assertEquals(Quota(total = 3044253, used = 2192504), snapshot.data)
        assertEquals(Quota(total = 3484, used = 297), snapshot.voice)
        assertEquals(Quota(total = 59, used = 0), snapshot.sms)
        assertNull(snapshot.voiceAddon)
        assertEquals(5, snapshot.remainDays)
        assertEquals("2026.10.01", snapshot.periodStart)
    }

    @Test
    fun `여러 항목은 합산하고 숫자가 아닌 항목은 건너뛴다`() {
        val json = """
            {"useDataList":[
              {"alloValue":"1000","useValue":"100"},
              {"alloValue":"500","useValue":"50"},
              {"alloValue":"확인불가","useValue":"1"}
            ]}
        """.trimIndent()
        val snapshot = parse(json)

        assertEquals(Quota(total = 1500, used = 150), snapshot.data)
        assertNull(snapshot.voice)
    }

    @Test
    fun `무제한 글자는 무제한으로 읽고 쓴 양은 그대로 더한다`() {
        val json = """
            {"useDataList":[
              {"alloValue":"1024","useValue":"100"},
              {"alloValue":"무제한","useValue":"512"}
            ]}
        """.trimIndent()
        val data = parse(json).data!!

        assertTrue(data.unlimited)
        assertEquals(612, data.used)
        assertEquals("무제한", UsageFormat.remaining(data, UsageFormat::dataKb))
        // 무제한이면 고리는 가득 찬 것으로 그린다
        assertEquals(1f, data.remainingRatio)
    }

    @Test
    fun `무제한을 큰 숫자로 보내도 알아본다`() {
        // 실제 제공량으로 나올 수 없는 값들: -1, Int 최대값, 9만 늘어선 숫자
        for (value in listOf("-1", "2147483647", "999999999", "999999")) {
            val data = parse("""{"useDataList":[{"alloValue":"$value","useValue":"1024"}]}""").data!!
            assertTrue(value, data.unlimited)
            assertEquals(value, 1024, data.used)
        }
    }

    @Test
    fun `평범한 제공량은 무제한이 아니다`() {
        val data = parse("""{"useDataList":[{"alloValue":"104857600","useValue":"0"}]}""").data!!
        assertFalse(data.unlimited)
        assertEquals(104857600, data.total)
    }

    @Test
    fun `부가통화는 음성과 따로 나눈다`() {
        val json = """
            {"useVoicList":[
              {"svcTypCd":"VM","alloValue":"무제한","useValue":"3484","itemName":"음성통화"},
              {"svcTypCd":"VD","alloValue":"18000","useValue":"1200","itemName":"부가통화 300분"}
            ]}
        """.trimIndent()
        val snapshot = parse(json)

        assertNotNull(snapshot.voice)
        assertTrue(snapshot.voice!!.unlimited)
        assertEquals(3484, snapshot.voice.used)
        assertEquals(Quota(total = 18000, used = 1200), snapshot.voiceAddon)
    }

    @Test
    fun `영상통화도 부가통화로 나눈다`() {
        val json = """
            {"useVoicList":[
              {"svcTypCd":"VM","alloValue":"18000","useValue":"600","itemName":"음성통화"},
              {"svcTypCd":"VV","alloValue":"1800","useValue":"60","itemName":"영상통화 30분"}
            ]}
        """.trimIndent()
        val snapshot = parse(json)

        assertEquals(Quota(total = 18000, used = 600), snapshot.voice)
        assertEquals(Quota(total = 1800, used = 60), snapshot.voiceAddon)
    }

    @Test
    fun `부가통화만 있으면 음성은 비고 부가통화만 채운다`() {
        val snapshot = parse("""{"useVoicList":[{"alloValue":"18000","useValue":"0","itemName":"부가통화 300분"}]}""")

        assertNull(snapshot.voice)
        assertEquals(Quota(total = 18000, used = 0), snapshot.voiceAddon)
    }

    @Test
    fun `이름은 평범하고 코드만 다르면 나누지 않는다`() {
        // 코드만 보고 나누면 일반 음성이 통째로 부가통화가 될 수 있어서, 이름에 부가 표시가 없으면 음성으로 둔다
        val snapshot = parse("""{"useVoicList":[{"svcTypCd":"VO","alloValue":"18000","useValue":"600","itemName":"기본 통화"}]}""")

        assertEquals(Quota(total = 18000, used = 600), snapshot.voice)
        assertNull(snapshot.voiceAddon)
    }

    @Test
    fun `무제한이 아닌 부가통화는 남은 양과 쓴 양을 함께 쓴다`() {
        val addon = Quota(total = 18000, used = 1200)

        assertEquals("280분 남음 · 사용 20분", UsageFormat.quotaLine(addon, UsageFormat::voiceMinutes))
    }
}
