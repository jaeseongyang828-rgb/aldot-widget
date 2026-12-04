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

/** 제공량과 사용량. 단위는 종류마다 다르다 (데이터 KB, 음성 초, 문자 건). */
@Serializable
data class Quota(val total: Long, val used: Long) {
    val remaining: Long get() = (total - used).coerceAtLeast(0)

    /** 남은 비율 0.0~1.0 */
    val remainingRatio: Float get() = if (total <= 0) 0f else remaining.toFloat() / total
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

fun RealTimeResponse.toSnapshot(line: UsageLine, fetchedAt: Instant) = UsageSnapshot(
    phoneMasked = line.phoneMasked,
    partnerName = line.carrierName,
    planName = line.planName,
    periodStart = firstDay,
    periodEnd = lastDay,
    remainDays = remainDay,
    data = useDataList.sumQuota(),
    voice = useVoicList.sumQuota(),
    sms = useSmsList.sumQuota(),
    fetchedAt = fetchedAt,
)

/**
 * 한 종류 안에 항목이 여러 개일 수 있다 (기본 제공 + 이월/추가 데이터 등). 숫자로 읽히는 항목만 합산한다.
 * 읽을 수 있는 항목이 하나도 없으면 null (화면에서 "정보 없음"으로 표시).
 */
private fun List<UsageItemDto>?.sumQuota(): Quota? {
    val parsed = this.orEmpty().mapNotNull { item ->
        val total = item.alloValue?.trim()?.toLongOrNull() ?: return@mapNotNull null
        val used = item.useValue?.trim()?.toLongOrNull() ?: 0L
        total to used
    }
    if (parsed.isEmpty()) return null
    return Quota(total = parsed.sumOf { it.first }, used = parsed.sumOf { it.second })
}

/** Instant를 JSON에 숫자(epoch 밀리초)로 저장한다. kotlinx.serialization은 java.time 타입을 기본 지원하지 않는다. */
object InstantAsEpochMillis : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("InstantAsEpochMillis", PrimitiveKind.LONG)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeLong(value.toEpochMilli())
    override fun deserialize(decoder: Decoder): Instant = Instant.ofEpochMilli(decoder.decodeLong())
}
