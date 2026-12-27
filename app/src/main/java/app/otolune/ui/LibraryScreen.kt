package app.otolune.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.spotify.Playlist
import app.otolune.spotify.Track

const val LIKED_TITLE = "좋아요 표시한 곡"

/** 표지가 거의 다 올라갔을 때 위쪽 막대를 보인다. */
private val BAR_START = 220.dp

/** 끝에서 이만큼 남으면 다음 쪽을 미리 불러온다. */
private const val PREFETCH_ROWS = 10
private const val SKELETON_ROWS = 8
private val LIKED_TINT = Color(0xFF2B3357)

fun countText(count: Int?): String? = count?.let { "${it}곡" }

private val SEARCH_SHAPE = RoundedCornerShape(16.dp)

@Composable
fun SearchScreen(model: AppViewModel) = Column(Modifier.fillMaxSize()) {
    ScreenTitle("검색")
    TextField(
        value = model.query,
        onValueChange = model::search,
        placeholder = { Text("곡, 아티스트, 앨범") },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        singleLine = true,
        shape = SEARCH_SHAPE,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp).frost(SEARCH_SHAPE),
    )
    model.searchResults?.let { TrackListView(model, it, emptyText = "‘${model.query}’에 대한 검색 결과가 없습니다") }
}

/** playlist 가 null 이면 좋아요 표시한 곡이다. */
@Composable
fun CollectionScreen(model: AppViewModel, playlist: Playlist?, tracks: PagedList<Track>) {
    val tint = if (playlist == null) LIKED_TINT else rememberCoverTint(playlist.cover)
    val background = Brush.verticalGradient(0f to tint, 0.55f to tint.copy(alpha = 0f))
    val listState = rememberLazyListState()
    val barStart = with(LocalDensity.current) { BAR_START.toPx() }
    val hasBar by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > barStart }
    }
    Box(Modifier.fillMaxSize().background(background)) {
        Box(Modifier.statusBarsPadding()) {
            TrackListView(model, tracks, "추가된 곡이 없습니다", playlist?.uri, listState) {
                CollectionHeader(model, playlist, tracks)
            }
        }
        CollectionBar(playlist?.name ?: LIKED_TITLE, tint, hasBar, model::goBack)
    }
}

/** 목록을 내리면 색과 제목이 나타나, 뒤로 가기 버튼이 곡과 겹쳐 보이지 않는다. */
@Composable
private fun CollectionBar(title: String, tint: Color, isShown: Boolean, onBack: () -> Unit) {
    val shown by animateFloatAsState(if (isShown) 1f else 0f, label = "bar")
    Row(
        Modifier.fillMaxWidth().drawBehind { drawRect(tint, alpha = shown) }.statusBarsPadding().padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionIcon(R.drawable.ic_back, "뒤로", onClick = onBack)
        Text(
            titleWithReading(title),
            Modifier.padding(start = 4.dp, end = 16.dp).graphicsLayer { alpha = shown },
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CollectionHeader(model: AppViewModel, playlist: Playlist?, tracks: PagedList<Track>) = Column(
    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    if (playlist == null) LikedCover(208.dp, corner = 12.dp) else Cover(playlist.cover, 208.dp, corner = 12.dp)
    Text(
        titleWithReading(playlist?.name ?: LIKED_TITLE),
        Modifier.padding(top = 18.dp),
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
    val count = countText(tracks.total ?: playlist?.trackCount)
    SecondaryText(listOfNotNull(playlist?.owner?.displayName, count).joinToString(" · "), Modifier.padding(top = 4.dp))
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val isReady = tracks.items.isNotEmpty()
        HeaderButton(R.drawable.ic_play, "재생", isReady, Modifier.weight(1f)) {
            model.playCollection(tracks.items, playlist?.uri, shuffle = false)
        }
        HeaderButton(R.drawable.ic_shuffle, "셔플", isReady, Modifier.weight(1f)) {
            model.playCollection(tracks.items, playlist?.uri, shuffle = true)
        }
    }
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
        modifier = modifier.pressScale(source, 0.95f).height(50.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp))
        Text(label, Modifier.padding(start = 6.dp), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TrackListView(
    model: AppViewModel,
    tracks: PagedList<Track>,
    emptyText: String,
    contextUri: String? = null,
    listState: LazyListState = rememberLazyListState(),
    header: (@Composable () -> Unit)? = null,
) {
    val current by model.playback.state.collectAsState()
    val liked by model.playback.liked.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }

    LoadMoreEffect(listState, tracks)
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = listPadding()) {
        if (header != null) item { header() }
        // 같은 곡이 두 번 들어 있을 수 있어 곡 주소를 키로 쓰지 않는다.
        itemsIndexed(tracks.items) { index, track ->
            TrackRow(
                track = track,
                isCurrent = track.uri == current?.uri,
                isPlaying = current?.isPlaying == true,
                onClick = { model.play(tracks.items, index, contextUri) },
                onLongClick = { editing = track.name },
                modifier = Modifier.animateItem(),
            ) {
                // 아직 모르는 동안 빈 하트를 보여 주면 「좋아요 안 함」으로 잘못 읽힌다.
                val isLiked = liked[track.uri]
                Box(Modifier.size(48.dp)) {
                    if (isLiked != null) LikeIcon(isLiked) { model.toggleLike(track.uri) }
                }
            }
        }
        listFooter(tracks, emptyText)
    }
    editing?.let { title -> EditReadingDialog(title) { editing = null } }
}

@Composable
private fun LoadMoreEffect(state: LazyListState, list: PagedList<*>) {
    val isNearEnd by remember(state, list) {
        derivedStateOf {
            val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.items.size - PREFETCH_ROWS
        }
    }
    // 실패했을 때 저절로 반복 요청하지 않도록, 다시 시도는 버튼으로만 한다.
    LaunchedEffect(isNearEnd, list.items.size) { if (isNearEnd && list.error == null) list.loadMore() }
}

private fun LazyListScope.listFooter(list: PagedList<*>, emptyText: String) = item { ListFooter(list, emptyText) }

/** 목록 끝에서 불러오는 중·실패·빈 목록을 알린다. */
@Composable
fun ListFooter(list: PagedList<*>, emptyText: String) {
    val error = list.error
    when {
        list.isLoading && list.items.isEmpty() -> Column {
            val pulse by rememberPulse()
            repeat(SKELETON_ROWS) { SkeletonRow(Modifier.graphicsLayer { alpha = pulse }) }
        }
        list.isLoading -> Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
        }
        error != null -> Column(Modifier.padding(20.dp)) {
            Text(error)
            TextButton(onClick = list::loadMore) { Text("다시 시도") }
        }
        list.items.isEmpty() -> Text(emptyText, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
