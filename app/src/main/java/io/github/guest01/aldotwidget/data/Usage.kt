package io.github.guest01.aldotwidget.data

import io.github.guest01.aldotwidget.data.api.LineDto
import io.github.guest01.aldotwidget.data.api.RealTimeResponse
import io.github.guest01.aldotwidget.data.api.UsageItemDto
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant

/**
 * 제공량과 사용량. 단위는 종류마다 다르다 (데이터 KB, 음성 초, 문자 건).
 * 무제한 요금제는 알닷이 제공량 대신 "무제한"이나 아주 큰 숫자를 보내서 [unlimited]로 표시한다.
 */
@Serializable
data class Quota(
    val total: Long,
    val used: Long,
    /** 무제한이면 true. 이때 제공량([total])은 알 수 없어 0이고, 화면에는 남은 양 대신 "무제한"을 쓴다 */
    val unlimited: Boolean = false,
) {
    val remaining: Long get() = (total - used).coerceAtLeast(0)

    /** 남은 비율 0.0~1.0. 무제한이면 늘 가득 찬 것으로 그린다 */
    val remainingRatio: Float get() = when {
        unlimited -> 1f
        total <= 0 -> 0f
        else -> remaining.toFloat() / total
    }
}

/** 화면과 위젯이 그리는 데 필요한 값만 모은 사용량 스냅샷 */
@Serializable
data class UsageSnapshot(
    val phoneMasked: String?,
    val partnerName: String?,
    val planName: String?,
    val periodStart: String?,
    val periodEnd: String?,
    val remainDays: Int?,
    val data: Quota?,
    val voice: Quota?,
    val sms: Quota?,
    /**
     * 부가통화(영상통화, 부가통화 300분처럼 일반 음성과 따로 주는 통화). 요금제에 없으면 null.
     * 음성 무제한 + 부가통화 300분 같은 요금제를 "음성 300분"으로 잘못 보이지 않게 따로 둔다.
     */
    val voiceAddon: Quota? = null,
    @Serializable(with = InstantAsEpochMillis::class)
    val fetchedAt: Instant,
)

/**
 * 사용량을 볼 수 있는 회선 하나. 여러 회선을 쓰는 계정에서 앱 화면에 골라 보여 준다.
 * 번호·요금제는 개인정보라 로그아웃하면 사용량과 함께 지운다 (UsageState).
 */
@Serializable
data class UsageLine(
    val entrId: String,
    val xuserId: String,
    /** 마스킹된 전화번호, 예: 010-12**-34** */
    val phoneMasked: String? = null,
    /** 파트너사 이름, 예: 티플러스 */
    val carrierName: String? = null,
    /** 요금제 이름 */
    val planName: String? = null,
    /**
     * 통신사 대표회선이면 true (v1.4.2). 통신사 사이트에서 대표회선을 바꾸면
     * 새로고침할 때 앱 화면도 이 회선으로 따라간다 (UsageSync).
     * 서버가 알려 주지 않으면 목록 첫 번째 회선이 대표회선이다 (UsageRepository.primaryLine)
     */
    val primary: Boolean = false,
)

/** 식별값이 없는 회선(로그인만 남은 빈 항목)은 고를 수 없으므로 목록에서 뺀다. */
fun LineDto.toUsageLine(): UsageLine? {
    val id = entrId?.takeIf { it.isNotBlank() } ?: return null
    val user = xuserId?.takeIf { it.isNotBlank() } ?: return null
    val primaryFlags = listOf(repYn, repLineYn, rprsYn, rprsLineYn, rprsSvcYn, mainYn, mainLineYn, basEntrYn, repNoYn, rprsNoYn)
    return UsageLine(
        entrId = id,
        xuserId = user,
        phoneMasked = encnTlno,
        carrierName = mvnopPtnNm,
        planName = ppNm,
        primary = primaryFlags.any { it.isYesFlag() },
    )
}

/** 서버가 "Y"·"1"·"true"처럼 참으로 보내는 값 */
private val YES_FLAGS = setOf("y", "yes", "1", "true")

private fun String?.isYesFlag(): Boolean {
    val text = this?.trim()?.lowercase() ?: return false
    return text in YES_FLAGS
}

fun List<LineDto>?.toUsageLines(): List<UsageLine> = orEmpty().mapNotNull { it.toUsageLine() }

fun RealTimeResponse.toSnapshot(line: UsageLine, fetchedAt: Instant): UsageSnapshot {
    val data = useDataList.sumQuota()
    val (voice, voiceAddon) = useVoicList.toVoiceQuotas()
    return UsageSnapshot(
        phoneMasked = line.phoneMasked,
        partnerName = line.carrierName,
        planName = line.planName,
        periodStart = firstDay,
        periodEnd = lastDay,
        remainDays = remainDay,
        data = data,
        voice = voice,
        sms = useSmsList.sumQuota().toSmsQuota(activePlan = data != null || voice != null || voiceAddon != null),
        voiceAddon = voiceAddon,
        fetchedAt = fetchedAt,
    )
}

/**
 * 문자 제공량. 알닷은 문자 무제한 요금제의 문자 정보를 두 가지 모양으로 보낸다.
 *
 * - useSmsList를 통째로 비워 보낸다 (null 또는 []). 음성·문자 무제한 요금제에서 흔하다
 * - 제공량 0(alloValue = "0")짜리 항목 하나로 쓴 양만 보낸다 (제공량 자리에 0을 채워 보낼 때)
 *
 * 둘 다 "무제한"으로 읽는다. 0건을 한도로 그대로 그리면 남은 문자가 0건인 요금제처럼 보인다.
 *
 * 다만 목록이 비어 있는 것만으로는 무제한인지 알 수 없다. 요금제가 살아 있는 회선
 * (데이터·음성 중 하나라도 온 응답)일 때만 무제한으로 보고, 아무것도 없는 응답은
 * 문자를 알 수 없는 대로 둔다 (화면에 "정보 없음").
 */
private fun Quota?.toSmsQuota(activePlan: Boolean): Quota? = when {
    this == null -> if (activePlan) Quota(total = 0, used = 0, unlimited = true) else null
    // 제공량 0에 쓴 양만 있는 항목 = 한도 없이 쓰는 문자
    !unlimited && total == 0L -> copy(unlimited = true)
    else -> this
}

/**
 * 제공량(alloValue) 자리에 오는 무제한 표기. 알닷은 "무제한" 대신 "기본"·"기본제공"·"무료"라고 적어 보내기도 한다.
 */
private val UNLIMITED_TOTAL_WORDS =
    listOf("무제한", "무한", "제한없음", "unlimited", "∞", "기본", "기본제공", "무료")

/**
 * 이름(itemName)에 오면 무제한인 표기 ("음성 무제한" 등).
 * "기본"은 "월 기본 제공 데이터"처럼 숫자 제공량에도 흔히 붙어서 이름으로는 읽지 않는다
 * (숫자를 무제한으로 덮어쓰면 남은 양을 잃는다).
 */
private val UNLIMITED_NAME_WORDS = listOf("무제한", "무한", "제한없음", "unlimited", "∞", "무료")

private fun String?.looksUnlimited(words: List<String>): Boolean {
    val text = this?.trim()?.lowercase() ?: return false
    return text.isNotEmpty() && words.any { text.contains(it) }
}

/**
 * 무제한을 아주 큰 숫자로 보내는 경우. 실제 제공량은 9999·999999·2147483647처럼
 * 9만 늘어선 값이나 -1로 나오지 않으므로 무제한으로 읽는다.
 */
private fun Long.isSentinelUnlimited(): Boolean =
    this < 0 || this == Int.MAX_VALUE.toLong() || (this >= 9_999L && toString().all { it == '9' })

private fun UsageItemDto.isUnlimitedItem(): Boolean {
    if (alloValue.looksUnlimited(UNLIMITED_TOTAL_WORDS) || itemName.looksUnlimited(UNLIMITED_NAME_WORDS)) return true
    val total = alloValue?.trim()?.toLongOrNull() ?: return false
    return total.isSentinelUnlimited()
}

/**
 * 제공량 자리가 비어 있는 항목. 알닷은 음성·문자 무제한 요금제의 항목을
 * {"alloValue":"", "useValue":"0", "itemName":"문자"}처럼 제공량 없이 보낸다.
 * 쓴 양이나 이름이 있어야 "무제한 항목"으로 보고, 아무것도 없는 빈 항목은 건너뛴다.
 */
private fun UsageItemDto.hasBlankTotal(): Boolean =
    alloValue.isNullOrBlank() && (!useValue?.trim().isNullOrBlank() || !itemName.isNullOrBlank())

/** 무제한으로 봐야 하는 항목 (무제한 글자·큰 숫자·비어 있는 제공량) */
private fun UsageItemDto.looksUnlimitedItem(): Boolean = isUnlimitedItem() || hasBlankTotal()

/**
 * 한 종류 안에 항목이 여러 개일 수 있다 (기본 제공 + 이월/추가 데이터 등).
 * 무제한 항목이 하나라도 있으면 무제한으로 보고, 쓴 양은 숫자로 읽히는 항목을 모두 더한다.
 * 숫자로 읽을 수 없는 항목만 있으면 null (화면에서 "정보 없음"으로 표시).
 */
internal fun List<UsageItemDto>?.sumQuota(): Quota? {
    var total = 0L
    var used = 0L
    var unlimited = false
    var seen = false
    for (item in this.orEmpty()) {
        val usedValue = (item.useValue?.trim()?.toLongOrNull() ?: 0L).coerceAtLeast(0)
        val totalValue = item.alloValue?.trim()?.toLongOrNull()
        if (item.looksUnlimitedItem()) {
            // 제공량이 비어 있는 항목도 무제한이다. 예전에는 여기서 건너뛰어 "정보 없음"이 됐다
            unlimited = true
        } else {
            // 숫자가 아닌 제공량은 합산하지 않는다 (무제한 글자는 위에서 걸러진다)
            if (totalValue == null) continue
            total += totalValue
        }
        used += usedValue
        seen = true
    }
    if (!seen) return null
    return if (unlimited) Quota(total = 0, used = used, unlimited = true) else Quota(total = total, used = used)
}

/** 일반 음성통화의 서비스 코드. 실제 응답의 "음성통화" 항목이 VM이다 */
private const val MAIN_VOICE_CODE = "VM"

/** 이름에 이 말이 들어가면 일반 음성이 아니라 부가통화다 (부가통화, 영상통화, 국제전화, 대표번호·전국대표번호) */
private val ADDON_VOICE_WORDS = listOf("부가", "영상", "국제", "대표", "전국")

private fun UsageItemDto.hasAddonVoiceName(): Boolean {
    val name = itemName?.trim().orEmpty()
    return name.isNotEmpty() && ADDON_VOICE_WORDS.any { name.contains(it) }
}

/** 부가통화: 이름이 부가·영상·국제·대표·전국이거나, 일반 음성(VM)이 아닌 통화 코드다 */
private fun UsageItemDto.isAddonVoice(): Boolean {
    if (hasAddonVoiceName()) return true
    val code = svcTypCd?.trim().orEmpty()
    return code.isNotEmpty() && code != MAIN_VOICE_CODE
}

/**
 * 음성 목록을 (음성, 부가통화)로 나눈다. 한쪽이 없으면 null.
 *
 * 부가통화(부가통화 300분, 영상통화 등)는 일반 음성과 따로 주는 통화라, 남은 300분을
 * "음성 300분"으로 보여 주면 남은 음성을 300분밖에 못 쓰는 것처럼 오해한다.
 */
internal fun List<UsageItemDto>?.toVoiceQuotas(): Pair<Quota?, Quota?> {
    val items = this.orEmpty()
    if (items.isEmpty()) return null to null
    val addon = items.filter { it.isAddonVoice() }
    val voice = items.filterNot { it.isAddonVoice() }
    if (voice.isEmpty()) {
        // 부가통화 항목만 있다 = 부가통화를 따로 주는 요금제다. 그런 요금제의 일반 음성은 늘 무제한이고
        // (음성 무제한 + 부가통화 300분), 알닷이 그 무제한 음성 항목을 빼고 보낼 때가 있다.
        // 300분을 음성 전체로 보여 주지 않도록 음성은 무제한으로 둔다
        val addonQuota = addon.sumQuota() ?: return items.sumQuota() to null
        return unlimitedVoice() to addonQuota
    }
    if (addon.isEmpty()) {
        // 음성 목록에 무제한 음성과 한도가 있는 항목이 함께 오면, 한도 쪽은 따로 주는 부가통화다
        // (음성 무제한 + 부가통화 300분). 알닷이 부가통화를 이름·코드로는 일반 음성처럼 보내기도 해서
        // "무제한 음성이 있다"는 사실로 가른다
        val unlimited = voice.filter { it.looksUnlimitedItem() }
        val limited = voice.filterNot { it.looksUnlimitedItem() }
        if (unlimited.isNotEmpty() && limited.isNotEmpty()) {
            return unlimited.sumQuota() to limited.sumQuota()
        }
    }
    return voice.sumQuota() to addon.sumQuota()
}

/** 쓴 양을 알 수 없을 때의 음성 무제한 (알닷이 무제한 음성 항목을 빼고 보내면 쓴 양도 알 수 없다) */
private fun unlimitedVoice(used: Long = 0L) = Quota(total = 0, used = used, unlimited = true)

/** Instant를 JSON에 숫자(epoch 밀리초)로 저장한다. kotlinx.serialization은 java.time 타입을 기본 지원하지 않는다. */
object InstantAsEpochMillis : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("InstantAsEpochMillis", PrimitiveKind.LONG)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeLong(value.toEpochMilli())
    override fun deserialize(decoder: Decoder): Instant = Instant.ofEpochMilli(decoder.decodeLong())
}
