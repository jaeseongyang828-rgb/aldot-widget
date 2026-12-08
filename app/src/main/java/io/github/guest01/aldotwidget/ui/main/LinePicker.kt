package io.github.guest01.aldotwidget.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.guest01.aldotwidget.R
import io.github.guest01.aldotwidget.data.UsageLine
import io.github.guest01.aldotwidget.ui.theme.AldotTheme

/**
 * 회선 목록에서 한 줄에 보여 줄 이름. 요금제 이름을 먼저 쓰고, 없으면 번호, 그것도 없으면 "회선"
 * (같은 요금제를 쓰는 회선이 둘이면 아래 줄의 번호로 구분한다).
 */
internal fun lineTitle(line: UsageLine): String =
    line.planName?.takeIf { it.isNotBlank() }
        ?: line.phoneMasked?.takeIf { it.isNotBlank() }
        ?: "회선"

/** 이름 아래 작은 줄: "티플러스 · 010-12**-34**" (없는 값은 빼고) */
internal fun lineSubtitle(line: UsageLine): String {
    val title = lineTitle(line)
    return listOfNotNull(
        line.carrierName?.takeIf { it.isNotBlank() },
        line.phoneMasked?.takeIf { it.isNotBlank() && it != title },
    ).joinToString(" · ")
}

/**
 * 회선 하나를 고르는 줄. 누르면 그 회선으로 바꾼다.
 * 고른 회선은 테마 색 바탕과 체크 표시로 알리고, 화면 읽기에는 "선택됨"으로 읽힌다.
 *
 * [trailing]은 줄 오른쪽 끝에 덧붙이는 것(회선 목록을 끌어 순서를 바꾸는 손잡이, v1.4.2)이다.
 * [isPrimary]면 통신사 대표회선이라는 `대표` 배지를 요금제 이름 옆에 붙인다 (v1.4.5).
 */
@Composable
internal fun LineOption(
    line: UsageLine,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPrimary: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AldotTheme.colors
    val subtitle = lineSubtitle(line)
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.stage else colors.bg)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(colors.segment),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_phone), contentDescription = null, tint = colors.sub, modifier = Modifier.size(17.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            // 요금제 이름이 길어도 `대표` 배지가 밀려나지 않도록 이름이 먼저 줄어든다 (배지 폭은 그대로)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    lineTitle(line), fontSize = 15.sp, lineHeight = 20.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isPrimary) {
                    PrimaryBadge(Modifier.padding(start = 6.dp))
                }
            }
            if (subtitle.isNotEmpty()) {
                Text(subtitle, fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) {
            Icon(
                painterResource(R.drawable.ic_check), contentDescription = "선택됨", tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
        }
        trailing?.invoke()
    }
}

/**
 * 통신사 대표회선 표시 (v1.4.5). 요금제 이름·번호 옆에 붙는 작은 알약 모양 `대표`.
 *
 * 고른 줄은 바탕이 옅은 테마 색([AldotTheme.colors.stage])이라 그 색을 반투명으로 겹쳐 두면
 * 어떤 바탕에서도 읽힌다. 화면 읽기에는 "대표회선"으로 읽힌다.
 */
@Composable
private fun PrimaryBadge(modifier: Modifier = Modifier) {
    val colors = AldotTheme.colors
    Text(
        "대표",
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Bold,
        color = colors.accent,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.accent.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .semantics { contentDescription = "대표회선" },
    )
}

/**
 * 홈 화면에서 회선을 고르는 시트. 회선이 2개 이상일 때만 연다.
 * 고르면 바로 닫히고 그 회선의 사용량을 새로 가져온다.
 *
 * v1.4.2: 각 줄 오른쪽의 손잡이(`≡`)를 위아래로 끌어 회선 순서를 바꿀 수 있다. 끌어 놓은 순서는
 * [onReorder]로 저장되어 이 시트와 설정·위젯 설정 목록이 그 순서를 따른다 (목록은 [ReorderableLineList]).
 *
 * @param primaryEntrId 통신사 대표회선의 entrId. 그 줄에 `대표` 배지를 붙인다 (v1.4.5)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinePickerSheet(
    lines: List<UsageLine>,
    selectedEntrId: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    onReorder: (List<String>) -> Unit = {},
    primaryEntrId: String? = null,
) {
    val colors = AldotTheme.colors
    // 저장된 선택이 목록에 없으면 첫 회선을 보고 있으므로 그것을 선택된 것으로 보여 준다
    val checked = lines.firstOrNull { it.entrId == selectedEntrId }?.entrId ?: lines.firstOrNull()?.entrId
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.bg,
        contentColor = colors.text,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.line) },
    ) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
                Text(
                    "회선 선택", fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold, color = colors.text,
                    modifier = Modifier.semantics { contentDescription = "회선 선택" },
                )
                Text(
                    "사용량을 볼 회선을 골라 주세요",
                    fontSize = 13.sp, lineHeight = 18.sp, color = colors.sub,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (lines.size > 1) {
                    Text(
                        "오른쪽 손잡이(≡)를 위아래로 끌면 순서를 바꿀 수 있어요",
                        fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                ReorderableLineList(
                    lines = lines,
                    selectedEntrId = checked,
                    onSelect = onPick,
                    onReorder = onReorder,
                    primaryEntrId = primaryEntrId,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
