package app.otolune.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.otolune.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

private const val SPARKS = 8
private val POP = spring<Float>(dampingRatio = 0.38f, stiffness = Spring.StiffnessMedium)

/** 좋아요를 켜면 하트가 뾱 튀어 오르고 둘레로 빛이 터진다. 끌 때는 조금 움츠러들기만 한다. */
@Composable
fun LikeIcon(isLiked: Boolean, iconSize: Dp = 22.dp, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scale = remember { Animatable(1f) }
    val burst = remember { Animatable(1f) }
    var pops by remember { mutableIntStateOf(0) }
    // 누르면 isLiked 가 먼저 바뀌므로 켰는지 껐는지는 누를 때 적어 둔다.
    var isTurningOn by remember { mutableStateOf(false) }
    // 곡이 바뀌어 하트 모양이 달라질 때가 아니라 눌렀을 때만 움직인다.
    LaunchedEffect(pops) {
        if (pops == 0) return@LaunchedEffect
        if (!isTurningOn) {
            burst.snapTo(1f)
            scale.snapTo(0.8f)
        } else {
            launch {
                burst.snapTo(0f)
                burst.animateTo(1f, tween(520, easing = LinearOutSlowInEasing))
            }
            scale.snapTo(0.3f)
        }
        scale.animateTo(1f, POP)
    }
    Box(contentAlignment = Alignment.Center) {
        Burst(Modifier.size(iconSize * 2.6f)) { burst.value }
        ActionIcon(
            icon = if (isLiked) R.drawable.ic_heart else R.drawable.ic_heart_outline,
            label = if (isLiked) stringResource(R.string.unlike) else stringResource(R.string.like),
            modifier = Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
            tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            iconSize = iconSize,
        ) {
            isTurningOn = !isLiked
            pops++
            haptics.performHapticFeedback(if (isLiked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
            onClick()
        }
    }
}

/** 표지를 두 번 두드렸을 때 가운데에서 튀어나왔다 사라지는 큰 하트. pops 가 늘 때마다 한 번 나온다. */
@Composable
fun HeartPop(pops: Int, size: Dp, modifier: Modifier = Modifier) {
    val scale = remember { Animatable(0f) }
    val leaving = remember { Animatable(1f) }
    val burst = remember { Animatable(1f) }
    LaunchedEffect(pops) {
        if (pops == 0) return@LaunchedEffect
        leaving.snapTo(0f)
        scale.snapTo(0.2f)
        launch {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(650, easing = LinearOutSlowInEasing))
        }
        scale.animateTo(1f, POP)
        leaving.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
    }
    Box(modifier.size(size * 2f), contentAlignment = Alignment.Center) {
        Burst(Modifier.fillMaxSize()) { burst.value }
        Icon(
            painterResource(R.drawable.ic_heart),
            contentDescription = null,
            modifier = Modifier.size(size).graphicsLayer {
                val shown = scale.value * (1f + 0.25f * leaving.value)
                scaleX = shown
                scaleY = shown
                translationY = -leaving.value * 28.dp.toPx()
                alpha = 1f - leaving.value
            },
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** 퍼지는 고리와 빛 조각. progress 가 0 에서 1 로 가는 동안만 보인다. */
@Composable
private fun Burst(modifier: Modifier, progress: () -> Float) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val p = progress()
        if (p <= 0f || p >= 1f) return@Canvas
        val reach = size.minDimension / 2
        drawCircle(color, reach * (0.35f + 0.4f * p), alpha = (1f - p) * 0.6f, style = Stroke(reach * 0.12f * (1f - p)))
        repeat(SPARKS) { index ->
            val angle = 2 * PI * index / SPARKS - PI / 2
            val distance = reach * (0.45f + 0.47f * p)
            val spot = center + Offset((cos(angle) * distance).toFloat(), (sin(angle) * distance).toFloat())
            drawCircle(if (index % 2 == 0) color else Color.White, reach * 0.075f * (1f - p * p), spot)
        }
    }
}
