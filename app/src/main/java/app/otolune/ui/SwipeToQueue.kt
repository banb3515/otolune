package app.otolune.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.otolune.R
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val TRIGGER = 72.dp
private val LIMIT = 104.dp

/** 곡을 오른쪽으로 밀면 재생목록에 추가한다. 같은 일을 곡 메뉴에서도 할 수 있어 접근성 동작은 따로 두지 않는다. */
@Composable
fun SwipeToQueue(isEnabled: Boolean, onQueue: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val trigger = with(density) { TRIGGER.toPx() }
    val limit = with(density) { LIMIT.toPx() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val offset = remember { Animatable(0f) }
    // 화면에 그리는 값은 한 박자 늦어, 손가락이 간 거리는 따로 센다.
    val pulled = remember { floatArrayOf(0f) }
    val drag = rememberDraggableState { delta ->
        val before = pulled[0]
        val next = (before + delta).coerceIn(0f, limit)
        // 놓으면 추가된다는 것을 손끝으로 알린다.
        if (before < trigger && next >= trigger) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        pulled[0] = next
        scope.launch { offset.snapTo(next) }
    }
    Box(
        modifier.draggable(
            drag,
            Orientation.Horizontal,
            enabled = isEnabled,
            onDragStopped = {
                if (pulled[0] >= trigger) onQueue()
                pulled[0] = 0f
                offset.animateTo(0f)
            },
        ),
    ) {
        Icon(
            painterResource(R.drawable.ic_queue_add),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp).size(26.dp).graphicsLayer {
                val progress = (offset.value / trigger).coerceIn(0f, 1f)
                alpha = progress
                scaleX = 0.6f + 0.4f * progress
                scaleY = scaleX
            },
        )
        Box(Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }) { content() }
    }
}
