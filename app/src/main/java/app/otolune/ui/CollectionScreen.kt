package app.otolune.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.spotify.Track
import app.otolune.text

/** 표지가 거의 다 올라갔을 때 위쪽 막대를 보인다. */
private val BAR_START = 220.dp
private val WIDE_BAR_START = 150.dp
private val WIDE_COVER = 144.dp

private val LIKED_TINT = Color(0xFF2B3357)

/** 플레이리스트와 앨범 화면의 머리에 보이는 것. */
private class Heading(val title: String, val detail: String, val cover: String?, val uri: String?, val isLiked: Boolean = false)

@Composable
fun CollectionScreen(model: AppViewModel, page: Detail.Collection) {
    val playlist = page.playlist
    val count = countText(page.tracks.total ?: playlist?.trackCount)
    val heading = Heading(
        title = playlist?.name ?: stringResource(R.string.liked_songs),
        detail = listOfNotNull(playlist?.owner?.displayName, count).joinToString(" · "),
        cover = playlist?.cover,
        uri = playlist?.uri,
        isLiked = playlist == null,
    )
    val canEdit = playlist != null && model.canEdit(playlist)
    TracksPage(model, heading, page.tracks, source = page.takeIf { canEdit }) {
        if (playlist != null && canEdit) {
            ActionIcon(R.drawable.ic_edit, stringResource(R.string.playlist_edit), iconSize = 22.dp) { model.openPlaylistEditor(playlist) }
        }
    }
}

@Composable
fun AlbumScreen(model: AppViewModel, page: Detail.AlbumPage) {
    val album = page.album
    val artists = album.artists.ifEmpty { page.tracks.items.firstOrNull()?.artists.orEmpty() }
    val names = artistsWithReading(artists.joinToString { it.name })
    val heading = Heading(
        title = album.name,
        detail = listOfNotNull(names.text.ifEmpty { null }, album.year, countText(page.tracks.total)).joinToString(" · "),
        cover = album.cover,
        uri = album.uri,
    )
    TracksPage(model, heading, page.tracks) {
        artists.firstOrNull { it.id != null }?.let { artist ->
            ActionIcon(R.drawable.ic_person, stringResource(R.string.go_to_artist), iconSize = 22.dp) { model.openArtist(artist) }
        }
    }
}

@Composable
private fun TracksPage(
    model: AppViewModel,
    heading: Heading,
    tracks: PagedList<Track>,
    source: Detail.Collection? = null,
    actions: @Composable () -> Unit = {},
) {
    val tint = if (heading.isLiked) LIKED_TINT else rememberCoverTint(heading.cover)
    val background = Brush.verticalGradient(0f to tint, 0.55f to tint.copy(alpha = 0f))
    val listState = rememberLazyListState()
    val barStart = with(LocalDensity.current) { (if (LocalIsWide.current) WIDE_BAR_START else BAR_START).toPx() }
    val hasBar by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > barStart }
    }
    Box(Modifier.fillMaxSize().background(background)) {
        Box(Modifier.statusBarsPadding()) {
            TrackListView(model, tracks, stringResource(R.string.collection_empty), heading.uri, listState, source, canSelect = true) {
                CollectionHeader(model, heading, tracks)
            }
        }
        val selection = model.selection?.takeIf { it.list === tracks }
        if (selection != null) {
            SelectionBar(model, selection, tint)
        } else {
            CollectionBar(heading.title, tint, hasBar, model::goBack) {
                if (tracks.items.isNotEmpty()) {
                    ActionIcon(R.drawable.ic_select, stringResource(R.string.select_songs), iconSize = 22.dp) {
                        model.selection = Selection(tracks, source, emptySet())
                    }
                }
                actions()
            }
        }
    }
}

/** 고른 곡을 한꺼번에 플레이리스트에 넣거나, 옮기거나, 뺀다. */
@Composable
private fun SelectionBar(model: AppViewModel, selection: Selection, tint: Color) = Row(
    Modifier.fillMaxWidth().background(tint).statusBarsPadding().padding(4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val tracks = selection.tracks
    val source = selection.source
    ActionIcon(R.drawable.ic_close, stringResource(R.string.cancel), iconSize = 22.dp, onClick = model::goBack)
    Text(
        if (tracks.isEmpty()) stringResource(R.string.select_songs) else stringResource(R.string.selected_count, tracks.size),
        Modifier.weight(1f).padding(horizontal = 4.dp),
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
    )
    if (tracks.isEmpty()) return@Row
    ActionIcon(R.drawable.ic_add, stringResource(R.string.add_to_playlist)) { model.choosePlaylistFor(PendingAdd(tracks)) }
    if (source != null) {
        ActionIcon(R.drawable.ic_move, stringResource(R.string.move_to_playlist)) { model.choosePlaylistFor(PendingAdd(tracks, source)) }
        ActionIcon(R.drawable.ic_remove, stringResource(R.string.remove_from_playlist)) { model.removeFromPlaylist(source, tracks) }
    }
}

/** 목록을 내리면 색과 제목이 나타나, 뒤로 가기 버튼이 곡과 겹쳐 보이지 않는다. */
@Composable
fun CollectionBar(title: String, tint: Color, isShown: Boolean, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    val shown by animateFloatAsState(if (isShown) 1f else 0f, label = "bar")
    Row(
        Modifier.fillMaxWidth().drawBehind { drawRect(tint, alpha = shown) }.statusBarsPadding().padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionIcon(R.drawable.ic_back, stringResource(R.string.back), onClick = onBack)
        Text(
            titleWithReading(title),
            Modifier.weight(1f).padding(start = 4.dp, end = 8.dp).graphicsLayer { alpha = shown },
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
private fun CollectionHeader(model: AppViewModel, heading: Heading, tracks: PagedList<Track>) {
    if (LocalIsWide.current) {
        // 높이가 낮은 화면이라 표지를 옆에 두고 곡을 더 보여 준다. 위에는 뒤로 가기 버튼이 있다.
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 56.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CollectionCover(heading, WIDE_COVER)
            Column(Modifier.weight(1f)) { CollectionInfo(model, heading, tracks, TextAlign.Start) }
        }
    } else {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CollectionCover(heading, 208.dp)
            Spacer(Modifier.height(18.dp))
            CollectionInfo(model, heading, tracks, TextAlign.Center)
        }
    }
}

@Composable
private fun CollectionCover(heading: Heading, size: Dp) =
    if (heading.isLiked) LikedCover(size, corner = 12.dp) else Cover(heading.cover, size, corner = 12.dp)

@Composable
private fun CollectionInfo(model: AppViewModel, heading: Heading, tracks: PagedList<Track>, align: TextAlign) {
    Text(
        titleWithReading(heading.title),
        style = MaterialTheme.typography.headlineSmall,
        textAlign = align,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
    SecondaryText(heading.detail, Modifier.padding(top = 4.dp))
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val isReady = tracks.items.isNotEmpty()
        HeaderButton(R.drawable.ic_play, stringResource(R.string.play), isReady, Modifier.weight(1f)) {
            model.playCollection(tracks.items, heading.uri, shuffle = false)
        }
        HeaderButton(R.drawable.ic_shuffle, stringResource(R.string.shuffle), isReady, Modifier.weight(1f)) {
            model.playCollection(tracks.items, heading.uri, shuffle = true)
        }
    }
    ResumeButton(model, heading.uri)
}

/** 이 목록에서 듣던 자리부터 튼다. 지금 그 곡을 듣고 있으면 보이지 않는다. */
@Composable
private fun ResumeButton(model: AppViewModel, contextUri: String?) {
    val points by model.resume.points.collectAsState()
    val current by model.playback.state.collectAsState()
    val point = points[contextUri] ?: return
    if (current?.isPlaying == true && current?.uri == point.trackUri) return
    val label = stringResource(R.string.resume_at, point.title, formatTime(point.positionMs))
    HeaderButton(R.drawable.ic_history, label, enabled = true, Modifier.fillMaxWidth().padding(top = 10.dp)) { model.resume(point) }
}

@Composable
private fun HeaderButton(icon: Int, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        interactionSource = source,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White.copy(alpha = 0.14f),
            contentColor = MaterialTheme.colorScheme.primary,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp),
        modifier = modifier.pressScale(source, 0.95f).height(50.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp))
        Text(label, Modifier.padding(start = 6.dp), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
