package app.otolune.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.library.SearchHistory
import app.otolune.spotify.Track
import app.otolune.text

/** 끝에서 이만큼 남으면 다음 쪽을 미리 불러온다. */
private const val PREFETCH_ROWS = 10
private const val SKELETON_ROWS = 8

@Composable
fun countText(count: Int?): String? = count?.let { pluralStringResource(R.plurals.songs, it, it) }

private val SEARCH_SHAPE = RoundedCornerShape(16.dp)

/** 받아쓰기가 돌려줄 후보의 수. */
private const val VOICE_RESULTS = 5

@Composable
fun SearchScreen(model: AppViewModel) = Column(Modifier.fillMaxSize()) {
    val focus = LocalFocusManager.current
    // 치는 도중의 글자가 쌓이지 않게, 찾기를 누르거나 결과를 쓸 때만 남긴다.
    val keepQuery = { model.searchHistory.add(model.query) }
    ScreenTitle(stringResource(R.string.search))
    TextField(
        value = model.query,
        onValueChange = model::search,
        placeholder = { Text(stringResource(R.string.search_hint)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = if (model.query.isEmpty()) null else ({
            ActionIcon(R.drawable.ic_close, stringResource(R.string.search_clear), iconSize = 20.dp) { model.search("") }
        }),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keepQuery(); focus.clearFocus() }),
        shape = SEARCH_SHAPE,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp).frost(SEARCH_SHAPE),
    )
    if (model.query.isBlank()) VoiceButtons(model)
    // 플레이리스트 목록을 다 받아야 그 안의 곡도 읽을 수 있다.
    val playlists = model.playlists
    LaunchedEffect(playlists.items.size, playlists.isLoading) {
        if (playlists.error == null) playlists.loadMore()
        if (!playlists.isLoading) model.loadLibraryIndex()
    }
    val matches = model.libraryMatches
    val header: (@Composable () -> Unit)? = if (matches.isEmpty()) null else ({ LibraryMatches(model, matches, keepQuery) })
    model.searchResults?.let {
        TrackListView(model, it, emptyText = stringResource(R.string.search_empty, model.query), header = header, onUse = keepQuery)
    }
    if (model.query.isBlank()) {
        RecentSearches(model.searchHistory) { query ->
            focus.clearFocus()
            model.search(query)
            keepQuery()
        }
    }
}

/** 받아쓰기는 한 번에 한 언어만 알아들어서, 말할 언어를 먼저 고른다. */
@Composable
private fun VoiceButtons(model: AppViewModel) {
    val listener = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        model.searchByVoice(result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty())
    }
    val prompt = stringResource(R.string.voice_prompt)
    fun listen(language: String) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, VOICE_RESULTS)
        try {
            listener.launch(intent)
        } catch (_: ActivityNotFoundException) {
            model.warnNoVoice()
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val own = stringResource(R.string.voice_own_language)
        listOf("ja-JP" to R.string.voice_japanese, own to R.string.voice_own).forEach { (language, label) ->
            OutlinedButton(onClick = { listen(language) }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 10.dp)) {
                Icon(painterResource(R.drawable.ic_mic), contentDescription = null, Modifier.size(18.dp))
                Text(stringResource(label), Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RecentSearches(history: SearchHistory, onPick: (String) -> Unit) {
    val queries by history.queries.collectAsState()
    if (queries.isEmpty()) return
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        item {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SearchTitle(stringResource(R.string.search_recent)) }
                TextButton(onClick = history::clear) { Text(stringResource(R.string.search_recent_clear)) }
            }
        }
        items(queries, key = { it }) { query ->
            Row(
                Modifier.animateItem().fillMaxWidth().pressable(pressedScale = 0.98f) { onPick(query) }.padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val faint = MaterialTheme.colorScheme.onSurfaceVariant
                Icon(painterResource(R.drawable.ic_history), contentDescription = null, Modifier.size(20.dp), tint = faint)
                Text(query, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ActionIcon(R.drawable.ic_close, stringResource(R.string.search_recent_remove, query), tint = faint, iconSize = 18.dp) {
                    history.remove(query)
                }
            }
        }
    }
}

/** 보관함에서 찾은 곡. 많아야 몇 곡이라 한꺼번에 그린다. */
@Composable
private fun LibraryMatches(model: AppViewModel, matches: List<Track>, onUse: () -> Unit) = Column {
    SearchTitle(stringResource(R.string.search_library))
    matches.forEachIndexed { index, track -> SongRow(model, track, onUse = onUse) { model.play(matches, index) } }
    SearchTitle(stringResource(R.string.search_spotify))
}

@Composable
private fun SearchTitle(text: String) =
    Text(text, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium)

/** 밀면 재생목록에 추가되고, 길게 누르면 메뉴가 뜨는 곡 한 줄. */
@Composable
private fun SongRow(
    model: AppViewModel,
    track: Track,
    modifier: Modifier = Modifier,
    source: Detail.Collection? = null,
    list: PagedList<Track>? = null,
    /** 재생하거나 재생목록에 넣거나 메뉴를 열 때 함께 부른다. */
    onUse: () -> Unit = {},
    onClick: () -> Unit,
) {
    val current by model.playback.state.collectAsState()
    val liked by model.playback.liked.collectAsState()
    val selection = model.selection?.takeIf { it.list === list }
    if (selection != null) {
        val isSelected = track.uri in selection.uris
        val toggle = { model.selection = selection.toggle(track) }
        TrackRow(
            track = track,
            isCurrent = track.uri == current?.uri,
            isPlaying = current?.isPlaying == true,
            onClick = toggle,
            onLongClick = toggle,
            modifier = modifier.semantics { selected = isSelected },
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(if (isSelected) R.drawable.ic_circle_check else R.drawable.ic_circle),
                    contentDescription = null,
                    Modifier.size(24.dp),
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    SwipeToQueue(isEnabled = !track.isLocal, onQueue = { onUse(); model.addToQueue(track) }, modifier) {
        TrackRow(
            track = track,
            isCurrent = track.uri == current?.uri,
            isPlaying = current?.isPlaying == true,
            onClick = { onUse(); onClick() },
            onLongClick = { onUse(); model.menu = TrackMenu(track, source, list) },
        ) {
            // 아직 모르는 동안 빈 하트를 보여 주면 「좋아요 안 함」으로 잘못 읽힌다.
            val isLiked = liked[track.uri]
            Box(Modifier.size(48.dp)) {
                if (isLiked != null) LikeIcon(isLiked) { model.toggleLike(track.uri) }
            }
        }
    }
}

@Composable
fun TrackListView(
    model: AppViewModel,
    tracks: PagedList<Track>,
    emptyText: String,
    contextUri: String? = null,
    listState: LazyListState = rememberLazyListState(),
    /** 곡을 뺄 수 있는 플레이리스트. */
    source: Detail.Collection? = null,
    /** 여러 곡을 고를 수 있는지. */
    canSelect: Boolean = false,
    onUse: () -> Unit = {},
    header: (@Composable () -> Unit)? = null,
) {
    LoadMoreEffect(listState, tracks)
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = listPadding()) {
        if (header != null) item { header() }
        // 같은 곡이 두 번 들어 있을 수 있어 곡 주소를 키로 쓰지 않는다.
        itemsIndexed(tracks.items) { index, track ->
            SongRow(model, track, Modifier.animateItem(), source, tracks.takeIf { canSelect }, onUse) { model.play(tracks.items, index, contextUri) }
        }
        listFooter(tracks, emptyText)
    }
}

@Composable
fun LoadMoreEffect(state: LazyListState, list: PagedList<*>) {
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
            Text(error.text())
            TextButton(onClick = list::loadMore) { Text(stringResource(R.string.retry)) }
        }
        list.items.isEmpty() -> Text(emptyText, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
