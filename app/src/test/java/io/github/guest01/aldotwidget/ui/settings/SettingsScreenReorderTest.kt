package io.github.guest01.aldotwidget.ui.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import io.github.guest01.aldotwidget.data.UsageState
import io.github.guest01.aldotwidget.data.linesInOrder
import io.github.guest01.aldotwidget.data.reorderedLineOrder
import io.github.guest01.aldotwidget.ui.main.lineTitle
import io.github.guest01.aldotwidget.ui.theme.AldotWidgetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 설정 화면의 '회선' 목록에서 드래그 손잡이로 순서 바꾸기 (v1.4.3).
 *
 * 화면은 회선마다 손잡이(≡)를 그리고, 손잡이의 "위로/아래로 옮기기" 동작(화면 읽기용)이 바꾼 순서를
 * onReorderLines로 넘긴다. 이 테스트는 그 순서를 저장 상태(UsageState.lineOrder)에 넣었을 때
 * 목록이 새 순서로 바뀌는지까지 본다(저장·반영). 손가락으로 끄는 동작 자체는 이 환경에서 주입할 수
 * 없어 기기에서 확인해야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class SettingsScreenReorderTest {

    @get:Rule
    val compose = createComposeRule()

    private val lines = listOf(
        UsageLine("E1", "X1", phoneMasked = "010-11**-11**", planName = "요금제 A"),
        UsageLine("E2", "X2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
        UsageLine("E3", "X3", phoneMasked = "010-33**-33**", planName = "요금제 C"),
    )

    /** 설정 화면의 회선 목록을 저장 상태와 이어 그린다 (순서를 바꾸면 lineOrder에 저장) */
    private fun showSettingsSection(state: () -> UsageState, onState: (UsageState) -> Unit) {
        compose.setContent {
            AldotWidgetTheme {
                val current = state()
                SettingsLineSection(
                    lines = current.linesInOrder(),
                    selectedEntrId = current.selectedEntrId,
                    onSelectLine = { onState(current.copy(selectedEntrId = it)) },
                    onReorderLines = { order -> onState(current.copy(lineOrder = reorderedLineOrder(current, order))) },
                )
            }
        }
    }

    @Test
    fun `설정의 회선 줄마다 순서 손잡이가 있고 첫 줄은 위로 옮길 수 없다`() {
        showSettingsSection({ UsageState(lines = lines) }, {})

        lines.forEach { compose.onNodeWithContentDescription("${lineTitle(it)} 순서 바꾸기").assertExists() }
        compose.onNodeWithContentDescription("요금제 A 순서 바꾸기")
            .assert(hasNoCustomAction("위로 옮기기"))
        compose.onNodeWithContentDescription("요금제 C 순서 바꾸기")
            .assert(hasNoCustomAction("아래로 옮기기"))
    }

    @Test
    fun `손잡이의 아래로 옮기기를 쓰면 바뀐 순서가 저장되고 목록도 그 순서로 바뀐다`() {
        var state by mutableStateOf(UsageState(lines = lines, selectedEntrId = "E1"))
        showSettingsSection({ state }, { state = it })

        compose.onNodeWithContentDescription("요금제 A 순서 바꾸기")
            .performCustomAccessibilityActionWithLabel("아래로 옮기기")
        compose.waitForIdle()

        // 같은 lineOrder에 저장되어 홈·위젯 설정이 보는 순서도 함께 바뀐다
        assertEquals(listOf("E2", "E1", "E3"), state.lineOrder)
        assertEquals(listOf("E2", "E1", "E3"), state.linesInOrder().map { it.entrId })
        // 바뀐 목록에서도 손잡이는 그대로 있고, 화면 읽기 동작도 새 자리에 맞게 붙는다
        compose.onNodeWithContentDescription("요금제 B 순서 바꾸기")
            .assert(hasNoCustomAction("위로 옮기기"))
        compose.onNodeWithContentDescription("요금제 C 순서 바꾸기")
            .assert(hasNoCustomAction("아래로 옮기기"))
    }

    @Test
    fun `회선 줄을 누르는 기존 선택 동작은 그대로다`() {
        var state by mutableStateOf(UsageState(lines = lines, selectedEntrId = "E1"))
        showSettingsSection({ state }, { state = it })

        compose.onNodeWithText("요금제 B").performClick()
        compose.waitForIdle()

        assertEquals("E2", state.selectedEntrId)
        // 줄을 누른 것만으로는 순서를 저장하지 않는다
        assertEquals(emptyList<String>(), state.lineOrder)
    }

    /** 이 요소에 그 이름의 화면 읽기 동작이 없는지 */
    private fun hasNoCustomAction(label: String) = SemanticsMatcher("$label 동작 없음") { node ->
        node.config.getOrNull(SemanticsActions.CustomActions)?.none { it.label == label } ?: true
    }
}
