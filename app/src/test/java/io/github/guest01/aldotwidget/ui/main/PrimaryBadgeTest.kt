package io.github.guest01.aldotwidget.ui.main

import android.app.Application
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import io.github.guest01.aldotwidget.data.ThemeColor
import io.github.guest01.aldotwidget.data.UsageLine
import io.github.guest01.aldotwidget.data.UsageState
import io.github.guest01.aldotwidget.data.toAccent
import io.github.guest01.aldotwidget.ui.settings.SettingsLineSection
import io.github.guest01.aldotwidget.ui.theme.AldotWidgetTheme
import io.github.guest01.aldotwidget.widget.WidgetConfigScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 회선 목록의 `대표` 배지 (v1.4.5).
 *
 * 통신사 대표회선으로 알려진 회선 줄에만 "대표회선" 표시가 붙는지, 그리고 그 줄이 아닌 줄에는
 * 붙지 않는지를 세 화면(홈 회선 선택 시트, 설정 '회선', 위젯 설정 '이 계정의 회선')에서 확인한다.
 * 실제 픽셀 모양은 이 환경에서 눈으로 볼 수 없어(에뮬레이터·기기 없음) 기기에서 확인해야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class PrimaryBadgeTest {

    @get:Rule
    val compose = createComposeRule()

    private val lines = listOf(
        UsageLine("E1", "X1", phoneMasked = "010-11**-11**", planName = "요금제 A"),
        UsageLine("E2", "X2", phoneMasked = "010-22**-22**", planName = "요금제 B"),
        UsageLine("E3", "X3", phoneMasked = "010-33**-33**", planName = "요금제 C"),
    )

    /** 화면 읽기로 읽히는 `대표` 배지의 개수 (줄의 선택 표시와 섞이지 않게 merged/unmerged 모두에서 센다) */
    private fun assertBadgeCount(expected: Int) =
        compose.onAllNodesWithContentDescription("대표회선", useUnmergedTree = true).assertCountEquals(expected)

    @Test
    fun `홈 회선 선택 시트는 대표회선 줄에만 대표 배지를 붙인다`() {
        compose.setContent {
            AldotWidgetTheme {
                LinePickerSheet(
                    lines = lines,
                    selectedEntrId = "E1",
                    onPick = {},
                    onDismiss = {},
                    primaryEntrId = "E2",
                )
            }
        }

        // 대표회선이 첫 줄이 아니어도 그 줄에 붙는다
        compose.onNode(hasText("요금제 B") and hasContentDescription("대표회선")).assertExists()
        compose.onNode(hasText("요금제 A") and hasContentDescription("대표회선")).assertDoesNotExist()
        compose.onNode(hasText("요금제 C") and hasContentDescription("대표회선")).assertDoesNotExist()
        assertBadgeCount(1)
        // 배지를 붙여도 줄의 다른 것들(손잡이)은 그대로다
        compose.onNodeWithContentDescription("요금제 B 순서 바꾸기").assertExists()
    }

    @Test
    fun `대표회선을 모르면 배지를 붙이지 않는다`() {
        compose.setContent {
            AldotWidgetTheme {
                LinePickerSheet(lines = lines, selectedEntrId = "E1", onPick = {}, onDismiss = {})
            }
        }

        assertBadgeCount(0)
        lines.forEach { compose.onNodeWithText(it.planName!!).assertExists() }
    }

    @Test
    fun `설정의 회선 목록도 대표회선 줄에 배지를 붙인다`() {
        compose.setContent {
            AldotWidgetTheme {
                SettingsLineSection(
                    lines = lines,
                    selectedEntrId = "E2",
                    onSelectLine = {},
                    onReorderLines = {},
                    primaryEntrId = "E3",
                )
            }
        }

        compose.onNode(hasText("요금제 C") and hasContentDescription("대표회선")).assertExists()
        assertBadgeCount(1)
    }

    @Test
    fun `위젯 설정의 이 계정의 회선도 서버가 알린 대표회선 줄에 배지를 붙인다`() {
        val flagged = listOf(lines[0], lines[1], lines[2].copy(primary = true))
        compose.setContent {
            AldotWidgetTheme {
                WidgetConfigScreen(
                    state = UsageState(lines = flagged, widgetLines = mapOf(7 to "E1")),
                    appWidgetId = 7,
                    isNewWidget = false,
                    appAccent = ThemeColor.DEFAULT.toAccent(),
                    appColorLabel = "파랑",
                    onSave = {},
                    onOpenApp = {},
                )
            }
        }

        compose.onNode(hasText("요금제 C") and hasContentDescription("대표회선")).assertExists()
        assertBadgeCount(1)
    }

    @Test
    fun `요금제 이름이 길어도 대표 배지와 손잡이 선택 표시가 함께 보인다`() {
        val long = listOf(
            UsageLine(
                "E1", "X1",
                phoneMasked = "010-11**-11**",
                planName = "[아이즈모바일][L]스페셜7GB+ 음성·문자 무제한 부가통화 300분 아주 긴 요금제 이름",
            ),
            lines[1],
        )
        compose.setContent {
            AldotWidgetTheme {
                SettingsLineSection(
                    lines = long,
                    selectedEntrId = "E1",
                    onSelectLine = {},
                    onReorderLines = {},
                    primaryEntrId = "E1",
                )
            }
        }

        // 고른 줄에는 체크 표시("선택됨")와 배지가 함께, 다른 줄에는 배지가 없다
        compose.onNode(hasContentDescription("선택됨") and hasContentDescription("대표회선")).assertExists()
        assertBadgeCount(1)
        compose.onNodeWithContentDescription("${lineTitle(long[0])} 순서 바꾸기").assertExists()
        // 줄이 깨지지 않고 두 회선이 모두 그려진다
        compose.onNodeWithText("요금제 B").assertExists()
    }
}
