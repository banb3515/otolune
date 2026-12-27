package app.otolune.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.otolune.R
import app.otolune.spotify.Playlist
import app.otolune.spotify.Track
import app.otolune.update.Release

private val EDGE = 20.dp
private const val SHORTCUT_PLAYLISTS = 5
private const val TOP_TRACK_ROWS = 4
private val TOP_TRACK_ROW_HEIGHT = 66.dp

@Composable
fun HomeScreen(model: AppViewModel, onOpenWeb: (String) -> Unit) {
    LaunchedEffect(Unit) { model.loadHome() }
    val release by model.updates.available.collectAsState()
    val isDismissed by model.updates.isDismissed.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        item {
            ScreenTitle(stringResource(R.string.home)) { SettingsAction(model) }
        }
        release?.takeIf { !isDismissed }?.let { found ->
            item(key = "update") {
                UpdateCard(found, Modifier.animateItem(), onOpen = { onOpenWeb(found.url) }, onDismiss = model.updates::dismiss)
            }
        }
        item { Shortcuts(model) }
        if (model.recentTracks.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.recently_played), Modifier.animateItem()) }
            item { Box(Modifier.animateItem()) { TrackCards(model, model.recentTracks) } }
        }
        if (model.topTracks.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.top_songs), Modifier.animateItem()) }
            item { Box(Modifier.animateItem()) { TopTracks(model, model.topTracks) } }
        }
        if (model.playlists.items.size > SHORTCUT_PLAYLISTS) {
            item { SectionTitle(stringResource(R.string.my_playlists), Modifier.animateItem()) }
            item { PlaylistCards(model.playlists.items.drop(SHORTCUT_PLAYLISTS), model::openPlaylist) }
        }
    }
}

@Composable
fun ScreenTitle(text: String, action: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(start = EDGE, end = 8.dp, top = 12.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
    action()
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier) = Text(
    text,
    modifier.padding(start = EDGE, end = EDGE, top = 32.dp, bottom = 12.dp),
    style = MaterialTheme.typography.titleLarge,
)

/** 자주 여는 것을 두 줄로 붙여 둔다. */
@Composable
private fun Shortcuts(model: AppViewModel) {
    val tiles: List<Playlist?> = listOf<Playlist?>(null) + model.playlists.items.take(SHORTCUT_PLAYLISTS)
    Column(Modifier.padding(horizontal = EDGE), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { playlist ->
                    ShortcutTile(playlist, Modifier.weight(1f)) {
                        if (playlist == null) model.openLiked() else model.openPlaylist(playlist)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private val TILE_SHAPE = RoundedCornerShape(12.dp)

@Composable
private fun UpdateCard(release: Release, modifier: Modifier, onOpen: () -> Unit, onDismiss: () -> Unit) = Row(
    modifier.fillMaxWidth().padding(start = EDGE, end = EDGE, bottom = 12.dp).pressable(TILE_SHAPE, onClick = onOpen).frost(TILE_SHAPE)
        .padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(R.string.update_available, release.version), style = MaterialTheme.typography.labelLarge)
        SecondaryText(stringResource(R.string.update_open_hint))
    }
    ActionIcon(R.drawable.ic_close, stringResource(R.string.dismiss), iconSize = 20.dp, onClick = onDismiss)
}

/** playlist 가 null 이면 좋아요 표시한 곡이다. */
@Composable
private fun ShortcutTile(playlist: Playlist?, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.height(58.dp).pressable(TILE_SHAPE, onClick = onClick).frost(TILE_SHAPE),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (playlist == null) LikedCover(58.dp, corner = 0.dp) else Cover(playlist.cover, 58.dp, corner = 0.dp)
    Text(
        if (playlist == null) titleWithReading(stringResource(R.string.liked_songs)) else titleWithReading(playlist.name),
        Modifier.padding(horizontal = 10.dp),
        style = MaterialTheme.typography.labelLarge,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun TrackCards(model: AppViewModel, tracks: List<Track>) = LazyRow(
    contentPadding = PaddingValues(horizontal = EDGE),
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    itemsIndexed(tracks, key = { _, track -> track.uri }) { index, track ->
        Column(
            Modifier.animateItem().width(144.dp).pressable(
                RoundedCornerShape(10.dp),
                onLongClick = { model.menu = TrackMenu(track) },
                onLongClickLabel = stringResource(R.string.more_options),
                onClick = { model.play(tracks, index) },
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Cover(track.cover, 144.dp, corner = 10.dp)
            Text(
                titleWithReading(track.name),
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            SecondaryText(artistsWithReading(track.artistNames))
        }
    }
}

@Composable
private fun PlaylistCards(playlists: List<Playlist>, onOpen: (Playlist) -> Unit) = LazyRow(
    contentPadding = PaddingValues(horizontal = EDGE),
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    items(playlists, key = { it.id }) { playlist ->
        Column(Modifier.animateItem().width(144.dp).pressable(RoundedCornerShape(10.dp)) { onOpen(playlist) }) {
            Cover(playlist.cover, 144.dp, corner = 10.dp)
            Text(
                titleWithReading(playlist.name),
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 네 줄씩 옆으로 넘기는 목록. 다음 묶음이 살짝 보여 넘길 수 있음을 알린다. */
@Composable
private fun TopTracks(model: AppViewModel, tracks: List<Track>) = BoxWithConstraints {
    val gridState = rememberLazyGridState()
    val playing by model.playback.state.collectAsState()
    val columnWidth = min(maxWidth * 0.88f, 380.dp)
    LazyHorizontalGrid(
        rows = GridCells.Fixed(TOP_TRACK_ROWS),
        state = gridState,
        flingBehavior = rememberSnapFlingBehavior(gridState),
        modifier = Modifier.fillMaxWidth().height(TOP_TRACK_ROW_HEIGHT * TOP_TRACK_ROWS),
    ) {
        itemsIndexed(tracks) { index, track ->
            TrackRow(
                track = track,
                isCurrent = track.uri == playing?.uri,
                isPlaying = playing?.isPlaying == true,
                onClick = { model.play(tracks, index) },
                onLongClick = { model.menu = TrackMenu(track) },
                modifier = Modifier.width(columnWidth),
            )
        }
    }
}
