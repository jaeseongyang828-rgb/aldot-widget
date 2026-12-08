package io.github.guest01.aldotwidget.screenshot

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.guest01.aldotwidget.data.UsageLine
import io.github.guest01.aldotwidget.ui.main.ReorderableLineList
import org.junit.Test

/**
 * 회선 목록의 `대표` 배지 모양 (v1.4.5).
 *
 * 밝은/어두운 화면에서 배지가 요금제 이름 옆에 알약처럼 붙고, 고른 줄의 체크 표시·손잡이(≡)와
 * 겹치지 않는지 눈으로 보려고 남긴다. 이름이 아주 긴 줄에서도 배지가 밀려나지 않는지 함께 본다.
 */
class LineBadgeScreenshotTest : ScreenshotTest() {

    private val lines = listOf(
        UsageLine("E1", "X1", phoneMasked = "010-11**-11**", planName = "요금제 A"),
        UsageLine("E2", "X2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
        UsageLine(
            "E3", "X3",
            phoneMasked = "010-33**-33**",
            planName = "[아이즈모바일][L]스페셜7GB+ 음성·문자 무제한 부가통화 300분",
        ),
    )

    @Test
    fun light() {
        show(dark = false) {
            Column(Modifier.width(390.dp).padding(16.dp)) {
                ReorderableLineList(
                    lines = lines,
                    selectedEntrId = "E2",
                    onSelect = {},
                    onReorder = {},
                    primaryEntrId = "E2",
                )
            }
        }
        shot("line-primary-badge")
    }

    @Test
    fun dark() {
        show(dark = true) {
            Column(Modifier.width(390.dp).padding(16.dp)) {
                ReorderableLineList(
                    lines = lines,
                    selectedEntrId = "E2",
                    onSelect = {},
                    onReorder = {},
                    primaryEntrId = "E2",
                )
            }
        }
        shot("line-primary-badge-dark")
    }

    @Test
    fun longNamePrimary() {
        show(dark = false) {
            Column(Modifier.width(390.dp).padding(16.dp)) {
                ReorderableLineList(
                    lines = lines,
                    selectedEntrId = "E3",
                    onSelect = {},
                    onReorder = {},
                    primaryEntrId = "E3",
                )
            }
        }
        shot("line-primary-badge-long")
    }
}
