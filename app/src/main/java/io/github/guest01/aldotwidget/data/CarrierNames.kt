package io.github.guest01.aldotwidget.data

/**
 * 통신사 이름 보존 (v1.3.2).
 *
 * 알닷의 회선 목록(lineInfo)은 회선마다 통신사 이름(mvnopPtnNm)을 주는데, 이 값이 가끔 빈 값으로 온다.
 * 그 응답을 그대로 저장하면 위젯 제목이 통신사 이름 대신 요금제 이름으로 바뀌고
 * ([UsageState.lineName]이 통신사 → 요금제 → 번호 순서로 고른다), 같은 통신사의 회선을 여러 개 쓰는
 * 사용자는 어느 위젯이 어느 회선인지 알아볼 수 없게 된다. 그래서 새 값에 이름이 비어 있으면
 * 이미 저장해 둔 이름을 그대로 쓴다.
 *
 * 저장하는 자리(snapshot / lineSnapshots / lines)마다 같은 규칙을 쓰도록 여기에 모아 두었다.
 * 안드로이드에 의존하지 않아 단위 테스트로 확인한다.
 */

/** 통신사 이름으로 쓸 수 있는 값. 앞뒤 공백을 떼고, 빈 값이면 null */
internal fun String?.carrierOrNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

/** 이 회선 정보가 알고 있는 통신사 이름 */
fun UsageLine.knownCarrierName(): String? = carrierName.carrierOrNull()

/** 이 사용량이 알고 있는 통신사 이름 */
fun UsageSnapshot.knownPartnerName(): String? = partnerName.carrierOrNull()

/** 새 회선 정보에 통신사 이름이 비어 있으면 [previous](예전에 저장해 둔 같은 회선)의 이름을 그대로 쓴다 */
fun UsageLine.keepingCarrierName(previous: UsageLine?): UsageLine {
    if (knownCarrierName() != null) return this
    val name = previous?.knownCarrierName() ?: return this
    return copy(carrierName = name)
}

/**
 * 새 사용량에 통신사 이름이 비어 있으면 예전 사용량들 중 처음 알고 있는 이름을 그대로 쓴다.
 * (앱에서 보던 값, 그 회선만 따로 받아 둔 값처럼 후보가 여럿일 수 있다)
 */
fun UsageSnapshot.keepingPartnerName(vararg previous: UsageSnapshot?): UsageSnapshot {
    if (knownPartnerName() != null) return this
    val name = previous.firstNotNullOfOrNull { it?.knownPartnerName() } ?: return this
    return copy(partnerName = name)
}

/** 통신사 이름이 비어 있으면 [name]으로 채운다 (회선 목록에만 이름이 남아 있는 경우) */
fun UsageSnapshot.withPartnerName(name: String?): UsageSnapshot {
    if (knownPartnerName() != null) return this
    val fallback = name.carrierOrNull() ?: return this
    return copy(partnerName = fallback)
}

/** 이 회선의 예전 사용량: 앱에서 보던 값이 이 회선 것이면 그것, 아니면 회선별로 받아 둔 값 */
fun UsageState.previousSnapshotOf(entrId: String?): UsageSnapshot? {
    val key = normalizeLineKey(entrId) ?: return null
    return snapshot?.takeIf { snapshotEntrId() == key } ?: lineSnapshot(key)
}

/** 회선 목록에서 이 회선의 줄 */
fun UsageState.lineOf(entrId: String?): UsageLine? {
    val key = normalizeLineKey(entrId) ?: return null
    return lines.firstOrNull { normalizeLineKey(it.entrId) == key }
}

/**
 * 회선별로 저장할 사용량([UsageState.lineSnapshots]). 이번 응답에 통신사 이름이 비어 있으면
 * 예전에 알아 둔 이름(그 회선의 저장된 사용량 → 회선 목록)으로 채운다.
 */
fun UsageState.keepingPartnerName(entrId: String, snapshot: UsageSnapshot): UsageSnapshot =
    snapshot.keepingPartnerName(previousSnapshotOf(entrId))
        .withPartnerName(lineOf(entrId)?.carrierName)
