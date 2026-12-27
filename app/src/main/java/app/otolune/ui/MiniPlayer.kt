package app.otolune.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.playback.NowPlaying

private val COVER_SIZE = 44.dp
private val COVER_CORNER = 10.dp

/** BottomPanel 위쪽의 작은 재생 막대. 왼쪽으로 밀면 다음 곡, 오른쪽으로 밀면 이전 곡이 따라 들어온다. */
@Composable
fun MiniPlayer(model: AppViewModel, track: NowPlaying, cover: ImageBitmap?, modifier: Modifier = Modifier) {
    val swipe = rememberSwipe(model, track, cover)
    Column(
        modifier.fillMaxWidth().then(swipe.gesture)
            .pressable(pressedScale = 0.98f, onClickLabel = stringResource(R.string.open_player)) { model.isPlayerOpen = true },
    ) {
        Row(Modifier.padding(start = 10.dp, top = 9.dp, end = 4.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).clipToBounds().onSizeChanged { swipe.width = it.width.toFloat() }) {
                Row(Modifier.graphicsLayer { translationX = swipe.offset.value }, verticalAlignment = Alignment.CenterVertically) {
                    TrackCover(cover, COVER_SIZE, COVER_CORNER, fades = !swipe.isSwitching)
                    AnimatedContent(
                        track.title to track.artist,
                        Modifier.weight(1f).padding(horizontal = 12.dp),
                        // 밀어서 넘길 때는 옆 곡이 이미 자리를 채우고 있어 글자까지 움직이면 두 번 바뀌어 보인다.
                        transitionSpec = { if (swipe.isSwitching) EnterTransition.None togetherWith ExitTransition.None else titleSwap() },
                        label = "mini",
                    ) { (title, artist) -> MiniTitles(title, artist) }
                }
                swipe.next?.let { NeighborRow(it) { swipe.offset.value + swipe.width } }
                swipe.previous?.let { NeighborRow(it) { swipe.offset.value - swipe.width } }
            }
            ActionIcon(
                icon = if (track.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                label = if (track.isPlaying) stringResource(R.string.pause) else stringResource(R.string.play),
                iconSize = 30.dp,
                onClick = model::togglePlay,
            )
            ActionIcon(R.drawable.ic_next, stringResource(R.string.next), iconSize = 28.dp, onClick = model::next)
        }
        val position = rememberPosition(track)
        val fraction = if (track.durationMs > 0) position.toFloat() / track.durationMs else 0f
        ProgressTrack(fraction, 2.dp)
    }
}

@Composable
private fun NeighborRow(neighbor: Neighbor, x: () -> Float) = Row(
    Modifier.clearAndSetSemantics {}.graphicsLayer { translationX = x() },
    verticalAlignment = Alignment.CenterVertically,
) {
    Cover(neighbor.art, COVER_SIZE, corner = COVER_CORNER)
    MiniTitles(neighbor.title, neighbor.artist, Modifier.weight(1f).padding(horizontal = 12.dp))
}

@Composable
private fun MiniTitles(title: String, artist: String, modifier: Modifier = Modifier) = Column(modifier) {
    Text(
        titleWithReading(title),
        Modifier.basicMarquee(),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
    SecondaryText(artistsWithReading(artist))
}
