package app.otolune.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.otolune.playback.NowPlaying

private val SHAPE = RoundedCornerShape(12.dp)

/** 재생 화면의 큰 표지. 옆으로 밀면 이전·다음 곡으로 가고, 두 번 두드리면 좋아요가 된다. */
@Composable
fun CoverPager(model: AppViewModel, track: NowPlaying, cover: ImageBitmap?, size: Dp, scale: () -> Float) {
    val swipe = rememberSwipe(model, track, cover)
    val haptics = LocalHapticFeedback.current
    var hearts by remember { mutableIntStateOf(0) }
    val uri by rememberUpdatedState(track.uri)
    // 옆 표지는 화면 여백 바깥에 있어 밀기 전에는 보이지 않는다.
    val gap = with(LocalDensity.current) { 48.dp.toPx() }
    Box(
        Modifier.fillMaxWidth().onSizeChanged { swipe.width = it.width + gap }.then(swipe.gesture).pointerInput(Unit) {
            detectTapGestures(
                onDoubleTap = {
                    val liked = uri ?: return@detectTapGestures
                    hearts++
                    haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                    // 이미 좋아요한 곡이면 하트만 보여 준다. 끄는 것은 하트 단추로만 한다.
                    if (model.playback.liked.value[liked] != true) model.toggleLike(liked)
                },
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        fun Modifier.page(x: () -> Float) = graphicsLayer {
            translationX = x()
            scaleX = scale()
            scaleY = scale()
        }.shadow(24.dp, SHAPE)
        Box(Modifier.page { swipe.offset.value }) { TrackCover(cover, size, corner = 12.dp, fades = !swipe.isSwitching) }
        swipe.next?.let { NeighborCover(it, size, Modifier.page { swipe.offset.value + swipe.width }) }
        swipe.previous?.let { NeighborCover(it, size, Modifier.page { swipe.offset.value - swipe.width }) }
        HeartPop(hearts, 120.dp)
    }
}

@Composable
private fun NeighborCover(neighbor: Neighbor, size: Dp, modifier: Modifier) =
    Box(modifier.clearAndSetSemantics {}) { Cover(neighbor.cover, size, corner = 12.dp) }
