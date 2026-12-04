package io.github.guest01.aldotwidget.data

import java.util.Locale

/** 사용량을 화면에 쓸 글자로 바꾼다. 예: 3044253 KB → "2.9 GB", 851749 KB → "831 MB" */
object UsageFormat {

    /** 무제한 요금제의 표기. 남은 양 자리에 이 글자를 쓴다 */
    const val UNLIMITED = "무제한"

    /**
     * GB는 소수점 한 자리까지 쓴다 (0.1 GB = 약 100 MB라 버리면 잃는 양이 크다).
     * MB는 정수로만 쓴다. 소수점 아래는 1 MB도 안 돼 의미가 적고, 계기판·위젯에서 자리만 차지한다.
     * 남은 양을 실제보다 많아 보이게 하지 않도록 반올림하지 않고 버린다 (1023.9 MB → "1023 MB", "1024 MB"가 되지 않게).
     */
    fun dataKb(kb: Long): String = when {
        kb >= KB_PER_GB -> String.format(Locale.ROOT, "%.1f GB", kb.toDouble() / KB_PER_GB)
        kb >= KB_PER_MB -> "${kb / KB_PER_MB} MB"
        else -> "$kb KB"
    }

    /** 분 단위만 (남은 통화량에서 초는 의미가 적고 위젯은 자리가 좁다). 예: 3484 → "58분", 7 → "0분" */
    fun voiceMinutes(seconds: Long): String = "${seconds / 60}분"

    fun smsCount(count: Long): String = "${count}건"

    /**
     * 남은 양. 무제한이면 아주 큰 숫자 대신 "무제한"이라고 쓴다.
     * 예: "831 MB", "58분", "무제한"
     */
    fun remaining(quota: Quota, format: (Long) -> String): String =
        if (quota.unlimited) UNLIMITED else format(quota.remaining)

    /** 쓴 양. 무제한 요금제에서 "얼마나 썼는지"는 그대로 보여 준다. 예: "2.1 GB", "212분" */
    fun used(quota: Quota, format: (Long) -> String): String = format(quota.used)

    /**
     * 남은 양과 쓴 양을 한 줄로. 예: "831 MB 남음 · 사용 2.1 GB", 무제한이면 "무제한 · 사용 9.3 GB"
     * (무제한은 남은 양이 없어서 남은 양 자리에 "무제한"을 쓴다)
     */
    fun quotaLine(quota: Quota, format: (Long) -> String): String =
        if (quota.unlimited) "$UNLIMITED · 사용 ${format(quota.used)}"
        else "${format(quota.remaining)} 남음 · 사용 ${format(quota.used)}"

    /** 남은 양과 전체량. 무제한이면 전체량을 알 수 없어 "무제한"만 쓴다. 예: "831 MB / 2.9 GB" */
    fun remainingOfTotal(quota: Quota, format: (Long) -> String): String =
        if (quota.unlimited) UNLIMITED else "${format(quota.remaining)} / ${format(quota.total)}"

    private const val KB_PER_MB = 1024L
    private const val KB_PER_GB = 1024L * 1024L
}
