package io.github.guest01.aldotwidget.widget

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.ExperimentalTestApi
import io.github.guest01.aldotwidget.data.ThemeColor
import io.github.guest01.aldotwidget.data.UsageLine
import io.github.guest01.aldotwidget.data.UsageState
import io.github.guest01.aldotwidget.data.linesInOrder
import io.github.guest01.aldotwidget.data.pinnableLines
import io.github.guest01.aldotwidget.data.reorderedLineOrder
import io.github.guest01.aldotwidget.data.toAccent
import io.github.guest01.aldotwidget.ui.main.lineTitle
import io.github.guest01.aldotwidget.ui.theme.AldotWidgetTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 위젯 설정 화면의 '이 계정의 회선' 목록에서 드래그 손잡이로 순서 바꾸기 (v1.4.3).
 *
 * 손잡이의 "위로/아래로 옮기기" 동작(화면 읽기용)이 넘긴 순서를 lineOrder에 저장했을 때,
 * `이 계정의 회선`과 `같이 새로고침할 회선`이 함께 새 순서로 그려지는지 본다.
 * 손가락으로 끄는 동작 자체는 이 환경에서 주입할 수 없어 기기에서 확인해야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class WidgetConfigScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val appWidgetId = 7

    private val lines = listOf(
        UsageLine("E1", "X1", phoneMasked = "010-11**-11**", planName = "요금제 A"),
        UsageLine("E2", "X2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
        UsageLine("E3", "X3", phoneMasked = "010-33**-33**", planName = "요금제 C"),
    )

    private fun initialState() = UsageState(lines = lines, widgetLines = mapOf(appWidgetId to "E1"))

    private fun show(state: () -> UsageState, onState: (UsageState) -> Unit) {
        compose.setContent {
            AldotWidgetTheme {
                // 위젯 설정은 '이 계정의 회선'을 번호가 있는 회선만 골라 저장된 순서로 보여 준다
                WidgetConfigScreen(
                    state = state(),
                    appWidgetId = appWidgetId,
                    isNewWidget = false,
                    appAccent = ThemeColor.DEFAULT.toAccent(),
                    appColorLabel = "파랑",
                    onSave = {},
                    onOpenApp = {},
                    onReorder = { order -> onState(state().copy(lineOrder = reorderedLineOrder(state(), order))) },
                )
            }
        }
    }

    @Test
    fun `위젯 설정의 이 계정의 회선에도 순서 손잡이가 있다`() {
        show({ initialState() }, {})

        pinnableLines(initialState()).forEach {
            compose.onNodeWithContentDescription("${lineTitle(it)} 순서 바꾸기").assertExists()
        }
    }

    @Test
    fun `손잡이로 바꾼 순서가 바로 lineOrder에 저장되어 목록이 새 순서가 된다`() {
        var state by mutableStateOf(initialState())
        show({ state }, { state = it })

        compose.onNodeWithContentDescription("요금제 A 순서 바꾸기")
            .performCustomAccessibilityActionWithLabel("아래로 옮기기")
        compose.waitForIdle()

        // 저장 버튼을 누르지 않아도 바로 저장되어 앱 화면·위젯 목록이 같은 순서를 본다
        assertEquals(listOf("E2", "E1", "E3"), state.lineOrder)
        assertEquals(listOf("E2", "E1", "E3"), state.linesInOrder().map { it.entrId })
        // `↻` 때 같이 새로고침할 회선 목록도 같은 순서를 쓴다
        assertEquals(
            listOf("E2", "E1", "E3"),
            io.github.guest01.aldotwidget.data.orderedLines(pinnableLines(state), state.lineOrder).map { it.entrId },
        )
        // 바뀐 뒤에도 두 목록이 그대로 그려진다
        compose.onNodeWithText("이 계정의 회선").assertExists()
        compose.onNodeWithText("↻ 누를 때 같이 새로고침할 회선").assertExists()
        assertTrue(state.lineOrder.isNotEmpty())
    }
}
