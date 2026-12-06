package io.github.guest01.aldotwidget.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.guest01.aldotwidget.data.RAINBOW_PERCENT_RANGE
import io.github.guest01.aldotwidget.data.QuickColor
import io.github.guest01.aldotwidget.data.argbPercent
import io.github.guest01.aldotwidget.data.rainbowColorArgb
import io.github.guest01.aldotwidget.data.rainbowStops
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 색 고르기 (v1.4.1). 첫 실행 안내·설정·위젯 설정에서 같은 부품을 쓴다.
 *
 * - 빠른 선택 9개: 빨·주·노·초·파·남·보 + 흰·검정 (동그라미, 고른 색에는 테두리)
 * - 무지개 슬라이더: 빨→주→노→초→파→남→보→빨 띠 위에서 0%~100%(Hue 0°~360°)를 조율하고 옆에 %를 보여 준다
 *
 * 빠른 버튼을 누르면 그 색의 Hue 위치로 슬라이더도 함께 움직인다. 흰·검정은 Hue가 없어서
 * 슬라이더는 마지막 자리에 두고 색만 바꾼다. [selectedArgb]가 null이면 아무것도 고르지 않은 상태다
 * (위젯 설정의 "앱 테마 따라가기").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeColorPicker(
    selectedArgb: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AldotTheme.colors
    // 슬라이더 손잡이 위치. 고른 색이 있으면 그 색의 Hue로 시작한다
    var percent by rememberSaveable { mutableFloatStateOf(argbPercentOr(selectedArgb)) }
    // 같은 퍼센트에서 여러 번 부르지 않게 마지막으로 넘긴 값(정수 %)을 기억한다
    var lastEmitted by remember { mutableIntStateOf(selectedArgb?.let(::argbKey) ?: -1) }
    // 위젯 설정을 다시 읽는 등 바깥에서 색이 바뀌면 손잡이도 따라간다 (끄는 동안에는 1% 안쪽 차이라 그대로)
    LaunchedEffect(selectedArgb) {
        val target = selectedArgb?.let(::argbKey)
        if (target != null && target >= 0 && abs(target - percent) > 1f) percent = target.toFloat()
    }

    Column(modifier) {
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            QuickColor.entries.forEach { quick ->
                val on = selectedArgb == quick.argb
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .selectable(
                            selected = on,
                            onClick = {
                                percent = quick.percent?.toFloat() ?: percent
                                lastEmitted = -1
                                onSelect(quick.argb)
                            },
                            role = Role.RadioButton,
                        )
                        .semantics { contentDescription = quick.label },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(34.dp)
                            // 고른 색은 겉에 테두리를 둘러 색만으로 구분하지 않게 한다
                            .then(if (on) Modifier.border(2.dp, colors.text, CircleShape) else Modifier)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(Color(quick.argb))
                            // 흰색·노랑처럼 바탕과 비슷한 색도 윤곽이 보이게 얇은 선을 둔다
                            .border(1.dp, colors.divider, CircleShape),
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Text(
                "무지개 색", fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = colors.muted,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.Text(
                "${percent.roundToInt()}%",
                fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = colors.text,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(52.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .clip(CircleShape)
                    .background(rainbowBrush())
                    // 흰색 카드에서도 띠의 양 끝이 보이게 얇은 테두리
                    .border(1.dp, colors.divider, CircleShape),
            )
            Slider(
                value = percent,
                onValueChange = { value ->
                    percent = value
                    val rounded = value.roundToInt().coerceIn(RAINBOW_PERCENT_RANGE)
                    if (rounded != lastEmitted) {
                        lastEmitted = rounded
                        onSelect(rainbowColorArgb(rounded))
                    }
                },
                valueRange = RAINBOW_PERCENT_RANGE.first.toFloat()..RAINBOW_PERCENT_RANGE.last.toFloat(),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "무지개 색으로 조율" },
                // 띠는 뒤에서 직접 그리고, 슬라이더는 투명한 트랙 위의 손잡이로만 쓴다
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                ),
            )
        }
    }
}

/** 슬라이더 뒤의 무지개 띠. 빠른 버튼 색을 각자의 Hue 위치에 두고 끝에서 빨강으로 돌아온다 */
private fun rainbowBrush(): Brush {
    val stops = rainbowStops()
    return Brush.horizontalGradient(
        colorStops = stops.map { (percent, argb) ->
            (percent / 100f).coerceIn(0f, 1f) to Color(argb)
        }.toTypedArray(),
    )
}

/** 고른 색의 Hue를 슬라이더 위치로. 흰·검정처럼 Hue가 없으면 0 */
private fun argbPercentOr(argb: Int?): Float = argb?.let { argbPercent(it) }?.toFloat() ?: 0f

/** 색을 정수 키로 (null은 -1). LaunchedEffect에서 위치를 비교하는 데 쓴다 */
private fun argbKey(argb: Int): Int = argbPercent(argb) ?: -1
