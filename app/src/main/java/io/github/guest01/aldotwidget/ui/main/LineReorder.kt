package io.github.guest01.aldotwidget.ui.main

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.guest01.aldotwidget.R
import io.github.guest01.aldotwidget.data.UsageLine
import io.github.guest01.aldotwidget.ui.theme.AldotTheme

/** 목록 한 줄과 그 아래 줄 사이의 여백. 끌어서 순서를 바꿀 때 한 칸의 거리에 함께 넣는다 */
internal val LineRowGap = 4.dp

/**
 * 회선 목록을 그리고, 각 줄 오른쪽의 손잡이(`≡`)를 위아래로 끌어 순서를 바꾼다 (v1.4.2, v1.4.3).
 *
 * 회선을 고르는 세 화면(홈의 회선 선택 시트, 설정의 '회선', 위젯 설정의 '이 계정의 회선')이 모두
 * 이 목록을 쓴다. 그래서 어느 화면에서 바꾼 순서든 같은 저장값([onReorder]로 entrId 목록을 넘긴다)을
 * 거쳐 세 화면과 위젯에 함께 반영된다. 통신사 대표회선 줄에는 `대표` 배지가 붙는다 (v1.4.5).
 *
 * 끌고 있는 줄만 [graphicsLayer]로 손가락을 따라 움직이고, 반 칸 넘게 움직이면 목록 안에서 자리를
 * 바꾼다. 줄 높이는 화면에서 재어 쓴다(큰 글자 설정에서도 칸이 어긋나지 않게). 손을 떼면 그 순서를
 * [onReorder]로 알린다. 손잡이 위에서만 끌기를 받아 목록 스크롤·줄 누르기와 부딪히지 않게 하고,
 * 화면 읽기(TalkBack)로도 쓸 수 있게 손잡이에 "위로/아래로 옮기기" 동작을 붙인다.
 *
 * @param selectedEntrId 지금 고른 회선. null이면 아무 줄도 고른 것으로 보이지 않는다(위젯 설정의 '따라가기')
 * @param onSelect 줄을 눌렀을 때. 순서를 바꾸는 끌기와는 겹치지 않는다
 * @param onReorder 순서가 바뀌었을 때(손을 뗐을 때·화면 읽기 동작) 새 entrId 순서
 * @param primaryEntrId 통신사 대표회선의 entrId. 그 줄에 `대표` 배지를 붙인다 (v1.4.5).
 *   서버가 준 목록에서 찾은 값을 넘겨서, 사용자가 끌어 순서를 바꿔도 배지는 같은 회선에 남는다
 * @param modifier 목록 전체에 붙일 것(스크롤·최대 높이 등). 목록은 이 위에 스스로 폭을 채운다
 */
@Composable
internal fun ReorderableLineList(
    lines: List<UsageLine>,
    selectedEntrId: String?,
    onSelect: (String) -> Unit,
    onReorder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    primaryEntrId: String? = null,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(LineRowGap),
) {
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
    Column(modifier.fillMaxWidth().selectableGroup(), verticalArrangement = verticalArrangement) {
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
                        selected = line.entrId == selectedEntrId,
                        onClick = { onSelect(line.entrId) },
                        isPrimary = line.entrId == primaryEntrId,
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
}

/**
 * 회선 줄 오른쪽의 드래그 손잡이 (v1.4.2, v1.4.4에서 점 6개(`⋮⋮`)에서 가로 세 줄(`≡`) 아이콘으로 교체).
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
            painterResource(R.drawable.ic_drag_handle),
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(20.dp),
        )
    }
}
