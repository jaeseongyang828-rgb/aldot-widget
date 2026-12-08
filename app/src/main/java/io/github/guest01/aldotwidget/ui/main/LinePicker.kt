package io.github.guest01.aldotwidget.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
 */
@Composable
internal fun LineOption(
    line: UsageLine,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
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
            Text(
                lineTitle(line), fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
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
 * 홈 화면에서 회선을 고르는 시트. 회선이 2개 이상일 때만 연다.
 * 고르면 바로 닫히고 그 회선의 사용량을 새로 가져온다.
 *
 * v1.4.2: 각 줄 오른쪽의 손잡이(`≡`)를 위아래로 끌어 회선 순서를 바꿀 수 있다. 끌어 놓은 순서는
 * [onReorder]로 저장되어 이 시트와 위젯 설정 목록이 그 순서를 따른다. 손잡이 위에서만 끌기를 받아
 * 목록 스크롤·줄 누르기와 부딪히지 않게 한다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinePickerSheet(
    lines: List<UsageLine>,
    selectedEntrId: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    onReorder: (List<String>) -> Unit = {},
) {
    val colors = AldotTheme.colors
    // 저장된 선택이 목록에 없으면 첫 회선을 보고 있으므로 그것을 선택된 것으로 보여 준다
    val checked = lines.firstOrNull { it.entrId == selectedEntrId }?.entrId ?: lines.firstOrNull()?.entrId
    // 화면에서 먼저 순서를 바꾸고, 손을 떼면 그 순서를 저장한다. 새 목록이 오면 그 목록의 순서로 다시 시작한다
    val order = remember(lines) { mutableStateListOf<UsageLine>().apply { addAll(lines) } }
    // 지금 끌고 있는 회선과 그 줄이 손가락을 따라 움직인 거리
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    // 한 줄의 높이(재어서 얻는다: 큰 글자 설정에서도 칸이 어긋나지 않게)
    var rowHeightPx by remember { mutableStateOf(0f) }
    val gapPx = with(LocalDensity.current) { LineRowGap.toPx() }
    val fallbackRowPx = with(LocalDensity.current) { 64.dp.toPx() }
    // 한 칸 움직이는 거리 = 줄 높이 + 줄 사이 여백
    val pitch = (if (rowHeightPx > 0f) rowHeightPx else fallbackRowPx) + gapPx
    val saveOrder = { onReorder(order.map { it.entrId }) }
    // 화면 읽기(TalkBack)로도 순서를 바꿀 수 있게 한 칸씩 옮기는 동작
    fun moveBy(entrId: String, delta: Int) {
        val index = order.indexOfFirst { it.entrId == entrId }
        val target = index + delta
        if (index < 0 || target !in order.indices) return
        order.add(target, order.removeAt(index))
        saveOrder()
    }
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
                Column(
                    Modifier
                        .padding(top = 12.dp)
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(LineRowGap),
                ) {
                    order.forEach { line ->
                        // key로 줄마다 자리를 고정해야, 순서를 바꿔도 끌고 있던 줄의 손가락 추적이 끊기지 않는다
                        key(line.entrId) {
                            val dragging = line.entrId == draggingKey
                            val index = order.indexOfFirst { it.entrId == line.entrId }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .onSizeChanged { if (it.height > 0) rowHeightPx = it.height.toFloat() }
                                    .zIndex(if (dragging) 1f else 0f)
                                    .graphicsLayer { translationY = if (dragging) dragOffset else 0f },
                            ) {
                                LineOption(
                                    line = line,
                                    selected = line.entrId == checked,
                                    onClick = { onPick(line.entrId) },
                                    trailing = {
                                        if (lines.size > 1) {
                                            DragHandle(
                                                label = "${lineTitle(line)} 순서 바꾸기",
                                                canMoveUp = index > 0,
                                                canMoveDown = index in 0 until order.lastIndex,
                                                onMoveUp = { moveBy(line.entrId, -1) },
                                                onMoveDown = { moveBy(line.entrId, 1) },
                                                onDragStart = {
                                                    draggingKey = line.entrId
                                                    dragOffset = 0f
                                                },
                                                onDrag = { delta ->
                                                    dragOffset += delta
                                                    val from = order.indexOfFirst { it.entrId == line.entrId }
                                                    if (from < 0) {
                                                        dragOffset = 0f
                                                    } else if (dragOffset > pitch / 2f && from < order.lastIndex) {
                                                        // 반 칸 넘게 내렸으면 아래 줄과 자리를 바꾼다
                                                        order.add(from + 1, order.removeAt(from))
                                                        dragOffset -= pitch
                                                    } else if (dragOffset < -pitch / 2f && from > 0) {
                                                        order.add(from - 1, order.removeAt(from))
                                                        dragOffset += pitch
                                                    }
                                                },
                                                onDragStop = {
                                                    draggingKey = null
                                                    dragOffset = 0f
                                                    saveOrder()
                                                },
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** 목록 한 줄과 그 아래 줄 사이의 여백. 끌어서 순서를 바꿀 때 한 칸의 거리에 함께 넣는다 */
private val LineRowGap = 4.dp

/**
 * 회선 줄 오른쪽의 드래그 손잡이 (v1.4.2).
 *
 * 이 영역에서만 위아래 끌기를 받아 목록 스크롤·줄 누르기와 부딪히지 않게 한다. 끌기는 [onDrag]로
 * 얼마나 움직였는지 알려 주고, 실제로 순서를 바꾸는 일은 부르는 쪽이 한다.
 */
@Composable
private fun DragHandle(
    label: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragStop: () -> Unit,
) {
    val colors = AldotTheme.colors
    val actions = buildList {
        if (canMoveUp) add(CustomAccessibilityAction("위로 옮기기") { onMoveUp(); true })
        if (canMoveDown) add(CustomAccessibilityAction("아래로 옮기기") { onMoveDown(); true })
    }
    Box(
        Modifier
            .size(width = 40.dp, height = 40.dp)
            .semantics {
                contentDescription = label
                if (actions.isNotEmpty()) customActions = actions
            }
            .pointerInput(label) {
                detectVerticalDragGestures(
                    onDragStart = { onDragStart() },
                    onDragEnd = { onDragStop() },
                    onDragCancel = { onDragStop() },
                    onVerticalDrag = { change, dragAmount ->
                        // 끌고 있는 동안에는 목록 스크롤·줄 누르기로 번지지 않게 이 손가락을 가져간다
                        change.consume()
                        onDrag(dragAmount)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_grip_vertical),
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(20.dp),
        )
    }
}
