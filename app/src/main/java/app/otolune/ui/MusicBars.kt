package app.otolune.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.currentCoroutineContext

private val BAR_WIDTH = 3.dp
private val BAR_GAP = 3.dp
private val TEXT_GAP = 10.dp

/** 제목이 줄을 다 채워도 이만큼은 보여 재생 중임을 알린다. */
private const val MIN_BARS = 6
private const val MAX_ALPHA = 0.6f

/** 멈췄을 때 막대가 바닥에 남는 정도 */
private const val PAUSED_LEVEL = 0.1f
private const val BEATS_PER_SECOND = 2f

/**
 * 지금 재생 중인 곡의 글자가 끝나는 곳(textEnd, px)부터 오른쪽 끝까지 음악 막대가 출렁인다. 멈추면 바닥으로 가라앉는다.
 * Spotify 는 소리 데이터를 주지 않아 실제 음량이 아니라 박자처럼 보이게 만든 움직임이다.
 */
@Composable
fun Modifier.musicBars(isCurrent: Boolean, isPlaying: Boolean, textEnd: Float): Modifier {
    val presence = animateFloatAsState(if (isCurrent) 1f else 0f, tween(450), label = "bars")
    val isVisible by remember { derivedStateOf { presence.value > 0f } }
    if (!isCurrent && !isVisible) return this

    val level = animateFloatAsState(if (isPlaying) 1f else PAUSED_LEVEL, tween(600), label = "level")
    // 발음이 늦게 붙어 글자가 길어져도 막대가 툭 끊기지 않고 밀려난다.
    val start = animateFloatAsState(textEnd, tween(300), label = "start")
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        // 시스템에서 애니메이션을 껐으면 막대를 세워만 둔다.
        val isMotionOff = currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f
        if (!isPlaying || isMotionOff) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                seconds.floatValue += (now - last) / 1_000_000_000f
                last = now
            }
        }
    }
    val color = MaterialTheme.colorScheme.primary
    // 상태를 그리기 단계에서만 읽어, 움직이는 동안 줄 전체를 다시 구성하지 않는다.
    return drawBehind { drawBars(color, start.value, presence.value, level.value, seconds.floatValue) }
}

private fun DrawScope.drawBars(color: Color, textEnd: Float, presence: Float, level: Float, seconds: Float) {
    val step = (BAR_WIDTH + BAR_GAP).toPx()
    val barWidth = BAR_WIDTH.toPx()
    val space = size.width - textEnd - TEXT_GAP.toPx()
    val count = (space / step).toInt().coerceAtLeast(MIN_BARS)
    // 오른쪽 끝에서부터 센다. 글자 길이가 달라도 막대가 항상 오른쪽에 맞는다.
    repeat(count) { index ->
        val height = (size.height * barHeight(index, seconds) * level * presence).coerceAtLeast(barWidth)
        drawRoundRect(
            color,
            topLeft = Offset(size.width - barWidth - index * step, size.height - height),
            size = Size(barWidth, height),
            cornerRadius = CornerRadius(barWidth / 2),
            // 글자에 가까울수록 옅다.
            alpha = MAX_ALPHA * presence * (count - index) / count,
        )
    }
}

/** 0~1. 빠르기가 다른 물결을 겹쳐 막대마다 다르게 움직이고, 박자마다 한 번씩 함께 튀어 오른다. */
private fun barHeight(index: Int, seconds: Float): Float {
    val waves = sin(seconds * 5.1f + index * 0.9f) + sin(seconds * 7.7f - index * 0.55f) + sin(seconds * 3.2f + index * 1.7f)
    val beat = exp(-3.5f * ((seconds * BEATS_PER_SECOND) % 1f)) * (0.6f + 0.4f * sin(index * 2.3f))
    return (0.36f + waves * 0.13f + beat * 0.28f).coerceIn(0.08f, 1f)
}
