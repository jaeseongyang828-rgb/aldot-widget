package io.github.guest01.aldotwidget.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 남은 양·쓴 양·무제한 표기를 한 곳에서 정한다 (앱 홈과 위젯이 같은 글자를 쓴다) */
class UsageFormatTest {

    private val data = Quota(total = 3_044_253, used = 2_192_504)
    private val unlimited = Quota(total = 0, used = 9L * 1024 * 1024 + 300 * 1024, unlimited = true)

    @Test
    fun `남은 양과 쓴 양을 함께 쓴다`() {
        assertEquals("831 MB 남음 · 사용 2.1 GB", UsageFormat.quotaLine(data, UsageFormat::dataKb))
        assertEquals("831 MB", UsageFormat.remaining(data, UsageFormat::dataKb))
        assertEquals("2.1 GB", UsageFormat.used(data, UsageFormat::dataKb))
        assertEquals("831 MB / 2.9 GB", UsageFormat.remainingOfTotal(data, UsageFormat::dataKb))
    }

    @Test
    fun `무제한은 남은 양 자리에 무제한을 쓰고 쓴 양은 그대로 보여 준다`() {
        assertEquals("무제한 · 사용 9.3 GB", UsageFormat.quotaLine(unlimited, UsageFormat::dataKb))
        assertEquals("무제한", UsageFormat.remaining(unlimited, UsageFormat::dataKb))
        assertEquals("무제한", UsageFormat.remainingOfTotal(unlimited, UsageFormat::dataKb))
        assertEquals("9.3 GB", UsageFormat.used(unlimited, UsageFormat::dataKb))
    }

    @Test
    fun `음성과 문자도 같은 규칙`() {
        val voice = Quota(total = 300L * 60, used = 87L * 60)
        assertEquals("213분 남음 · 사용 87분", UsageFormat.quotaLine(voice, UsageFormat::voiceMinutes))
        assertEquals("무제한 · 사용 0건", UsageFormat.quotaLine(Quota(0, 0, unlimited = true), UsageFormat::smsCount))
    }

    @Test
    fun `무제한은 고리를 가득 채운 것으로 그린다`() {
        assertEquals(1f, unlimited.remainingRatio)
        assertEquals(0L, unlimited.remaining)
    }

    @Test
    fun `무제한이 아닌 값은 예전과 같이`() {
        val quota = Quota(total = 15L * 1024 * 1024, used = 9L * 1024 * 1024 + 300 * 1024)
        assertEquals(15L * 1024 * 1024 - 9L * 1024 * 1024 - 300 * 1024, quota.remaining)
        assertEquals(0.38f, quota.remainingRatio, 0.01f)
    }
}
