package app.otolune.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import app.otolune.playback.NowPlaying
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 너비의 이만큼 밀면 곡을 넘긴다. */
private const val SWIPE_FRACTION = 0.25f
private val FLING_SPEED = 700.dp

/** 곡이 정말 바뀔 때까지 이만큼 기다린다. */
private const val SWITCH_WAIT_MS = 2_500L
private const val COVER_WAIT_MS = 900L
private const val RESISTANCE = 0.45f

/** 옆으로 밀어 곡을 넘기는 동작. 작은 재생 막대와 재생 화면이 함께 쓴다. */
class Swipe(private val neighbors: () -> Pair<Neighbor?, Neighbor?>) {
    val offset = Animatable(0f)
    var width by mutableFloatStateOf(1f)
    var isSwitching by mutableStateOf(false)

    /** 넘어가는 동안 곡 정보가 바뀌어도 보이던 옆 곡이 갈리지 않게 붙잡아 둔다. */
    var held by mutableStateOf<Pair<Neighbor?, Neighbor?>?>(null)
    var gesture: Modifier = Modifier

    /** 손가락이 있는 자리. offset 은 조금 늦게 따라오므로 움직임은 여기에 모은다. */
    var target = 0f
    var following: Job? = null

    val previous: Neighbor? get() = (held ?: neighbors()).first
    val next: Neighbor? get() = (held ?: neighbors()).second
}

@Composable
fun rememberSwipe(model: AppViewModel, track: NowPlaying, cover: ImageBitmap?): Swipe {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val swipe = remember(model) { Swipe { model.previousUp to model.nextUp } }
    val key by rememberUpdatedState(track.title to track.artist)
    val shownCover by rememberUpdatedState(cover)
    val flingSpeed = with(LocalDensity.current) { FLING_SPEED.toPx() }
    val settle = spring<Float>(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)

    suspend fun finish(velocity: Float) {
        val offset = swipe.offset
        val direction = sign(offset.value)
        val isFar = abs(offset.value) > swipe.width * SWIPE_FRACTION
        val isFlung = abs(velocity) > flingSpeed && sign(velocity) == direction
        if (!isFar && !isFlung) {
            offset.animateTo(0f, settle, velocity)
            return
        }
        val beforeKey = key
        val beforeCover = shownCover
        val neighbor = if (direction < 0) swipe.next else swipe.previous
        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        if (direction < 0) model.next() else model.previousTrack()
        if (neighbor == null) {
            // 옆 곡을 모르면 빈칸을 보이지 않고 제자리로 돌아와, 곡이 바뀔 때 글자가 흘러 바뀐다.
            offset.animateTo(0f, settle)
            return
        }
        swipe.held = swipe.previous to swipe.next
        swipe.isSwitching = true
        try {
            offset.animateTo(direction * swipe.width, settle, velocity)
            val isChanged = withTimeoutOrNull(SWITCH_WAIT_MS) { snapshotFlow { key }.first { it != beforeKey } } != null
            if (isChanged) {
                // 새 표지까지 도착한 뒤 자리를 바꿔야 이전 표지가 비치지 않는다. 같은 앨범이면 바뀌지 않아 시간이 끝난다.
                withTimeoutOrNull(COVER_WAIT_MS) { snapshotFlow { shownCover }.first { it !== beforeCover } }
                withFrameNanos { }
                withFrameNanos { }
                offset.snapTo(0f)
            } else {
                offset.animateTo(0f, settle)
            }
        } finally {
            swipe.held = null
            swipe.isSwitching = false
        }
    }

    val state = rememberDraggableState { delta ->
        // 옆 곡을 모르는 쪽으로는 뻑뻑하게 조금만 밀린다.
        val moved = swipe.target + delta
        val hasNeighbor = if (moved < 0) swipe.next != null else swipe.previous != null
        swipe.target = if (hasNeighbor) moved.coerceIn(-swipe.width, swipe.width) else swipe.target + delta * RESISTANCE
        val target = swipe.target
        swipe.following = scope.launch { swipe.offset.snapTo(target) }
    }
    swipe.gesture = Modifier.draggable(
        state,
        Orientation.Horizontal,
        enabled = !swipe.isSwitching,
        onDragStarted = { swipe.target = swipe.offset.value },
        // 끌기를 막는 순간 제스처 쪽 코루틴이 취소되므로 화면의 스코프에서 마무리한다.
        onDragStopped = { velocity ->
            scope.launch {
                swipe.following?.join()
                finish(velocity)
            }
        },
    )
    return swipe
}
