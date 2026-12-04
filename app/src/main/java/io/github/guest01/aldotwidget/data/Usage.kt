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
)

/** 식별값이 없는 회선(로그인만 남은 빈 항목)은 고를 수 없으므로 목록에서 뺀다. */
fun LineDto.toUsageLine(): UsageLine? {
    val id = entrId?.takeIf { it.isNotBlank() } ?: return null
    val user = xuserId?.takeIf { it.isNotBlank() } ?: return null
    return UsageLine(entrId = id, xuserId = user, phoneMasked = encnTlno, carrierName = mvnopPtnNm, planName = ppNm)
}

fun List<LineDto>?.toUsageLines(): List<UsageLine> = orEmpty().mapNotNull { it.toUsageLine() }

fun RealTimeResponse.toSnapshot(line: UsageLine, fetchedAt: Instant): UsageSnapshot {
    val (voice, voiceAddon) = useVoicList.toVoiceQuotas()
    return UsageSnapshot(
        phoneMasked = line.phoneMasked,
        partnerName = line.carrierName,
        planName = line.planName,
        periodStart = firstDay,
        periodEnd = lastDay,
        remainDays = remainDay,
        data = useDataList.sumQuota(),
        voice = voice,
        sms = useSmsList.sumQuota(),
        voiceAddon = voiceAddon,
        fetchedAt = fetchedAt,
    )
}

/**
 * 알닷이 무제한을 나타낼 때 쓰는 글자. 제공량 자리에 "무제한"이라고 적어 보내기도 한다.
 * 이름(itemName)에 들어 있어도 무제한으로 본다 ("월 기본 제공 데이터(무제한)" 등).
 */
private val UNLIMITED_WORDS = listOf("무제한", "무한", "제한없음", "unlimited", "∞")

private fun String?.looksUnlimited(): Boolean {
    val text = this?.trim()?.lowercase() ?: return false
    return text.isNotEmpty() && UNLIMITED_WORDS.any { text.contains(it) }
}

/**
 * 무제한을 아주 큰 숫자로 보내는 경우. 실제 제공량은 9999·999999·2147483647처럼
 * 9만 늘어선 값이나 -1로 나오지 않으므로 무제한으로 읽는다.
 */
private fun Long.isSentinelUnlimited(): Boolean =
    this < 0 || this == Int.MAX_VALUE.toLong() || (this >= 9_999L && toString().all { it == '9' })

private fun UsageItemDto.isUnlimitedItem(): Boolean {
    if (alloValue.looksUnlimited() || itemName.looksUnlimited()) return true
    val total = alloValue?.trim()?.toLongOrNull() ?: return false
    return total.isSentinelUnlimited()
}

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
        val unlimitedItem = item.isUnlimitedItem() || (totalValue != null && totalValue.isSentinelUnlimited())
        if (unlimitedItem) {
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

/** 이름에 이 말이 들어가면 일반 음성이 아니라 부가통화다 */
private val ADDON_VOICE_WORDS = listOf("부가", "영상", "국제")

private fun UsageItemDto.hasAddonVoiceName(): Boolean {
    val name = itemName?.trim().orEmpty()
    return name.isNotEmpty() && ADDON_VOICE_WORDS.any { name.contains(it) }
}

/** 부가통화: 이름이 부가·영상·국제이거나, 일반 음성(VM)이 아닌 통화 코드다 */
private fun UsageItemDto.isAddonVoice(): Boolean {
    if (hasAddonVoiceName()) return true
    val code = svcTypCd?.trim().orEmpty()
    return code.isNotEmpty() && code != MAIN_VOICE_CODE
}

/**
 * 음성 목록을 (음성, 부가통화)로 나눈다. 한쪽이 없으면 null.
 * 이름이나 코드로만 나누므로, 나눠 봤더니 일반 음성이 하나도 없으면(코드만 다른 경우 등)
 * 나눌 기준이 없다고 보고 통째로 일반 음성으로 보여 준다.
 */
internal fun List<UsageItemDto>?.toVoiceQuotas(): Pair<Quota?, Quota?> {
    val items = this.orEmpty()
    if (items.isEmpty()) return null to null
    val addon = items.filter { it.isAddonVoice() }
    val voice = items.filterNot { it.isAddonVoice() }
    if (voice.isEmpty()) {
        // 이름으로 부가통화라고 적힌 항목만 있으면 정말 부가통화만 주는 요금제다
        return if (addon.all { it.hasAddonVoiceName() }) {
            null to addon.sumQuota()
        } else {
            items.sumQuota() to null
        }
    }
    return voice.sumQuota() to addon.sumQuota()
}

/** Instant를 JSON에 숫자(epoch 밀리초)로 저장한다. kotlinx.serialization은 java.time 타입을 기본 지원하지 않는다. */
object InstantAsEpochMillis : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("InstantAsEpochMillis", PrimitiveKind.LONG)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeLong(value.toEpochMilli())
    override fun deserialize(decoder: Decoder): Instant = Instant.ofEpochMilli(decoder.decodeLong())
}
