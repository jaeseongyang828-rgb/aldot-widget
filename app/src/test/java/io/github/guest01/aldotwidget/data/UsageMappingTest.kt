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
    fun `부가통화만 있으면 음성은 무제한, 부가통화는 따로 보여 준다`() {
        // 부가통화를 따로 주는 요금제는 일반 음성이 무제한이다. 알닷이 그 음성 항목을 빼고
        // 300분 부가통화만 보내도 300분이 "음성 300분"으로 보이지 않아야 한다
        val snapshot = parse("""{"useVoicList":[{"alloValue":"18000","useValue":"0","itemName":"부가통화 300분"}]}""")

        assertNotNull(snapshot.voice)
        assertTrue(snapshot.voice!!.unlimited)
        assertEquals(0, snapshot.voice.used)
        assertEquals(Quota(total = 18000, used = 0), snapshot.voiceAddon)
    }

    @Test
    fun `이름 없이 코드만 다른 통화 항목도 부가통화로 나누고 음성은 무제한으로 둔다`() {
        // 알닷이 부가통화 300분을 이름 없이 일반 음성과 다른 코드로만 보내는 경우
        val snapshot = parse("""{"useVoicList":[{"svcTypCd":"VD","alloValue":"18000","useValue":"120"}]}""")

        assertTrue(snapshot.voice!!.unlimited)
        assertEquals(Quota(total = 18000, used = 120), snapshot.voiceAddon)
    }

    @Test
    fun `일반 음성 항목 하나만 있으면 그 한도를 그대로 쓴다`() {
        // 코드가 일반 음성(VM)이면 부가통화가 아니라 그 요금제의 음성 한도다
        val snapshot = parse("""{"useVoicList":[{"svcTypCd":"VM","alloValue":"18000","useValue":"600","itemName":"음성통화"}]}""")

        assertEquals(Quota(total = 18000, used = 600), snapshot.voice)
        assertNull(snapshot.voiceAddon)
    }

    @Test
    fun `음성 무제한 옆의 한도 항목은 부가통화로 나눈다`() {
        // 음성 무제한 요금제의 부가통화 300분을 알닷이 일반 음성처럼(이름·코드 모두) 보내도
        // 무제한 음성이 있다는 사실로 가려낸다
        val json = """
            {"useVoicList":[
              {"svcTypCd":"VM","alloValue":"","useValue":"120","itemName":"음성통화"},
              {"svcTypCd":"VM","alloValue":"18000","useValue":"0","itemName":"음성통화"}
            ]}
        """.trimIndent()
        val snapshot = parse(json)

        assertTrue(snapshot.voice!!.unlimited)
        assertEquals(120, snapshot.voice.used)
        assertEquals(Quota(total = 18000, used = 0), snapshot.voiceAddon)
        assertEquals("무제한 · 사용 2분", UsageFormat.quotaLine(snapshot.voice, UsageFormat::voiceMinutes))
    }

    @Test
    fun `제공량이 비어 있는 음성·문자는 무제한으로 읽고 쓴 양을 더한다`() {
        // 사용자 폰의 실제 응답 모양: 음성·문자 무제한 요금제는 제공량(alloValue)을 비워 보낸다
        val json = """
            {"useVoicList":[{"svcTypCd":"VM","svcUnitCd":"M","alloValue":"","useValue":"0","itemName":"음성통화"}],
             "useSmsList":[{"svcTypCd":"SS","svcUnitCd":"O","alloValue":"","useValue":"7","itemName":"문자"}]}
        """.trimIndent()
        val snapshot = parse(json)

        assertTrue(snapshot.voice!!.unlimited)
        assertEquals(0, snapshot.voice.used)
        assertTrue(snapshot.sms!!.unlimited)
        assertEquals(7, snapshot.sms.used)
        assertEquals("무제한", UsageFormat.remaining(snapshot.sms, UsageFormat::smsCount))
        assertEquals("사용 7건", "사용 ${UsageFormat.used(snapshot.sms, UsageFormat::smsCount)}")
    }

    @Test
    fun `문자 목록이 비어 있는 무제한 요금제는 문자를 무제한으로 읽는다`() {
        // 사용자 폰의 실제 요금제([아이즈모바일][L]스페셜7GB+) 모양: 음성은 무제한으로 오는데
        // 문자는 useSmsList가 통째로 비어 있다. 예전에는 문자만 "정보 없음"으로 보였다
        for (smsList in listOf("null", "[]")) {
            val json = """
                {"useDataList":[{"alloValue":"7340032","useValue":"277504","itemName":"월 기본 제공 데이터"}],
                 "useVoicList":[{"svcTypCd":"VM","alloValue":"","useValue":"0","itemName":"음성통화"}],
                 "useSmsList":$smsList}
            """.trimIndent()
            val snapshot = parse(json)

            assertTrue(smsList, snapshot.voice!!.unlimited)
            val sms = snapshot.sms
            assertNotNull(smsList, sms)
            val smsQuota = sms!!
            assertTrue(smsList, smsQuota.unlimited)
            assertEquals(smsList, 0L, smsQuota.used)
            assertEquals(smsList, "무제한", UsageFormat.remaining(smsQuota, UsageFormat::smsCount))
            assertEquals(smsList, "사용 0건", "사용 ${UsageFormat.used(smsQuota, UsageFormat::smsCount)}")
        }
    }

    @Test
    fun `부가통화만 있는 회선도 문자 목록이 비어 있으면 문자를 무제한으로 읽는다`() {
        val snapshot = parse("""{"useVoicList":[{"alloValue":"18000","useValue":"0","itemName":"부가통화 300분"}]}""")

        assertTrue(snapshot.voice!!.unlimited)
        assertEquals(Quota(total = 18000, used = 0), snapshot.voiceAddon)
        val sms = snapshot.sms
        assertNotNull(sms)
        val smsQuota = sms!!
        assertTrue(smsQuota.unlimited)
        assertEquals(0L, smsQuota.used)
    }

    @Test
    fun `제공량 0짜리 문자 항목은 무제한으로 읽고 쓴 양은 그대로 둔다`() {
        // 알닷이 문자 무제한을 alloValue = "0"으로 보내는 경우
        val json = """
            {"useDataList":[{"alloValue":"7340032","useValue":"277504"}],
             "useSmsList":[{"svcTypCd":"SS","svcUnitCd":"O","alloValue":"0","useValue":"3","itemName":"문자"}]}
        """.trimIndent()
        val sms = parse(json).sms!!

        assertTrue(sms.unlimited)
        assertEquals(3, sms.used)
        assertEquals("무제한", UsageFormat.remaining(sms, UsageFormat::smsCount))
        assertEquals("무제한 · 사용 3건", UsageFormat.quotaLine(sms, UsageFormat::smsCount))
    }

    @Test
    fun `제공량도 쓴 양도 이름도 없는 빈 항목은 무제한으로 읽지 않는다`() {
        assertNull(parse("""{"useSmsList":[{"svcTypCd":"SS"}]}""").sms)
    }

    @Test
    fun `요금제 정보가 아무것도 없는 응답은 문자를 무제한으로 지어내지 않는다`() {
        // 데이터·음성·부가통화가 하나도 없는데 문자 목록만 비어 있는 응답은 회선 정보가 없는 것이다
        assertNull(parse("""{"remainDay":5}""").sms)
    }

    @Test
    fun `기본·무료 글자를 제공량에 쓰면 무제한으로 읽는다`() {
        for (value in listOf("기본", "기본제공", "무료")) {
            val sms = parse("""{"useSmsList":[{"alloValue":"$value","useValue":"3"}]}""").sms!!
            assertTrue(value, sms.unlimited)
            assertEquals(value, 3, sms.used)
        }
    }

    @Test
    fun `이름에 기본이 들어가도 숫자 제공량은 그대로 쓴다`() {
        // "월 기본 제공 데이터"의 "기본"을 무제한으로 읽으면 남은 7GB를 잃는다
        val data = parse("""{"useDataList":[{"alloValue":"7340032","useValue":"277504","itemName":"월 기본 제공 데이터"}]}""").data!!

        assertEquals(Quota(total = 7340032, used = 277504), data)
    }

    @Test
    fun `무제한이 아닌 부가통화는 남은 양과 쓴 양을 함께 쓴다`() {
        val addon = Quota(total = 18000, used = 1200)

        assertEquals("280분 남음 · 사용 20분", UsageFormat.quotaLine(addon, UsageFormat::voiceMinutes))
    }
}
