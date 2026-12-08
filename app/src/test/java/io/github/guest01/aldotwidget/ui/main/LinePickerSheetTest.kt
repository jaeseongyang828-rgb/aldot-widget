package io.github.guest01.aldotwidget.ui.main

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.ExperimentalTestApi
import io.github.guest01.aldotwidget.data.UsageLine
import io.github.guest01.aldotwidget.ui.theme.AldotWidgetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 회선 선택 시트의 줄과 순서 손잡이 (v1.4.2).
 *
 * 순서를 바꾸는 계산은 저장소 쪽(LineOrderTest)에서 확인한다. 여기서는 화면이 회선마다 손잡이를
 * 그리고, 손잡이의 "위로/아래로 옮기기" 동작(화면 읽기용)이 바뀐 순서를 onReorder로 넘기는지 본다.
 * (손가락으로 끄는 동작 자체는 이 환경에서 주입할 수 없어 기기에서 확인해야 한다)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class LinePickerSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private val lines = listOf(
        UsageLine("E1", "X1", phoneMasked = "010-11**-11**", planName = "요금제 A"),
        UsageLine("E2", "X2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
        UsageLine("E3", "X3", phoneMasked = "010-33**-33**", planName = "요금제 C"),
    )

    @Test
    fun `회선 줄을 누르면 그 회선을 고른다`() {
        var picked: String? = null
        compose.setContent {
            AldotWidgetTheme {
                LinePickerSheet(lines = lines, selectedEntrId = "E1", onPick = { picked = it }, onDismiss = {})
            }
        }

        compose.onNodeWithText("요금제 B").assertExists()
        compose.onNodeWithText("요금제 B").performClick()
        assertEquals("E2", picked)
    }

    @Test
    fun `회선마다 순서 손잡이가 있고 첫 줄은 위로 옮길 수 없다`() {
        compose.setContent {
            AldotWidgetTheme {
                LinePickerSheet(lines = lines, selectedEntrId = "E1", onPick = {}, onDismiss = {})
            }
        }

        lines.forEach { compose.onNodeWithContentDescription("${lineTitle(it)} 순서 바꾸기").assertExists() }
        compose.onNodeWithContentDescription("요금제 A 순서 바꾸기")
            .assert(hasNoCustomAction("위로 옮기기"))
    }

    @Test
    fun `손잡이의 아래로 옮기기를 쓰면 바뀐 순서를 알려 준다`() {
        var saved: List<String>? = null
        compose.setContent {
            AldotWidgetTheme {
                LinePickerSheet(
                    lines = lines,
                    selectedEntrId = "E1",
                    onPick = {},
                    onDismiss = {},
                    onReorder = { saved = it },
                )
            }
        }

        compose.onNodeWithContentDescription("요금제 A 순서 바꾸기")
            .performCustomAccessibilityActionWithLabel("아래로 옮기기")

        assertEquals(listOf("E2", "E1", "E3"), saved)
    }

    /** 이 요소에 그 이름의 화면 읽기 동작이 없는지 */
    private fun hasNoCustomAction(label: String) = SemanticsMatcher("$label 동작 없음") { node ->
        node.config.getOrNull(SemanticsActions.CustomActions)?.none { it.label == label } ?: true
    }
}
