package app.otolune.ui

import android.app.Application
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.otolune.App
import app.otolune.Message
import app.otolune.R
import app.otolune.playback.NowPlaying
import app.otolune.spotify.Device
import app.otolune.spotify.Page
import app.otolune.spotify.Playlist
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.Track
import app.otolune.userMessage
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 탭 위에 겹쳐 여는 화면. */
sealed interface Detail {
    data object Settings : Detail

    /** playlist 가 null 이면 좋아요 표시한 곡이다. */
    data class Collection(val playlist: Playlist?, val tracks: PagedList<Track>) : Detail
}

enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    HOME(R.string.home, R.drawable.ic_tab_home, R.drawable.ic_tab_home_on),
    SEARCH(R.string.search, R.drawable.ic_tab_search, R.drawable.ic_tab_search_on),
    LIBRARY(R.string.library, R.drawable.ic_tab_library, R.drawable.ic_tab_library_on),
}

/** 스크롤할 때 이어서 불러오는 목록. */
class PagedList<T : Any>(
    private val scope: CoroutineScope,
    private val fetch: suspend (offset: Int) -> Page<T>,
    private val onLoaded: suspend (List<T>) -> Unit = {},
) {
    var items by mutableStateOf<List<T>>(emptyList())
        private set
    var total by mutableStateOf<Int?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Message?>(null)
        private set
    private var offset = 0
    var hasMore by mutableStateOf(true)
        private set
    private var job: Job? = null

    fun loadMore() {
        if (isLoading || !hasMore) return
        isLoading = true
        error = null
        job = scope.launch {
            val page = try {
                fetch(offset)
            } catch (e: IOException) {
                error = e.userMessage()
                isLoading = false
                return@launch
            }
            val loaded = page.items.filterNotNull()
            offset += page.items.size
            hasMore = page.next != null && page.items.isNotEmpty()
            total = page.total
            items = items + loaded
            isLoading = false
            onLoaded(loaded)
        }
    }

    fun reload() {
        job?.cancel()
        items = emptyList()
        total = null
        offset = 0
        hasMore = true
        isLoading = false
        loadMore()
    }

    fun cancel() = job?.cancel()
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = App.graph(application)
    val playback = graph.playback
    val auth = graph.auth
    val pronunciation = graph.pronunciation
    val notificationPlayer = graph.notificationPlayer
    val phoneSession = graph.phoneSession
    val library = graph.library
    val sleepTimer = graph.sleepTimer

    var tab by mutableStateOf(Tab.HOME)
        private set
    var detail by mutableStateOf<Detail?>(null)
        private set
    var isPlayerOpen by mutableStateOf(false)
    var query by mutableStateOf("")
        private set

    val playlists = PagedList(viewModelScope, graph.api::playlists)
    val liked = trackList(isLikedList = true) { offset ->
        graph.api.likedTracks(offset).let { page -> Page(page.items.map { it?.track }, page.next, page.total) }
    }
    var recentTracks by mutableStateOf<List<Track>>(emptyList())
        private set
    var topTracks by mutableStateOf<List<Track>>(emptyList())
        private set
    var searchResults by mutableStateOf<PagedList<Track>?>(null)
        private set
    private var searchJob: Job? = null

    private var neighborShuffle: Boolean? = null
    private var history by mutableStateOf(PlayHistory())
    var nextUp by mutableStateOf<Neighbor?>(null)
        private set

    /** 앱을 켠 뒤 지나온 곡만 안다. 짐작해서 보여 주면 다른 곡으로 바뀌어 보인다. */
    val previousUp: Neighbor? get() = history.past.lastOrNull()

    /** 곡이 바뀔 때마다 화면이 부른다. 다음 곡을 모르면 비워 두고, 재생 막대는 제자리에서 바뀐다. */
    suspend fun updateNeighbors(track: NowPlaying) {
        val before = history
        history = before.moveTo(track.asNeighbor())
        val isSameTrack = before.current?.title == track.title
        // 곡이 바뀐 직후에는 믹스 여부가 조금 늦게 온다. 그것만으로 다시 받지 않는다.
        val isOnlyLate = isSameTrack && neighborShuffle == null && nextUp != null
        neighborShuffle = track.shuffle
        if (isOnlyLate) return
        if (!isSameTrack) nextUp = null
        if (!auth.isLoggedIn.value) return
        nextUp = try {
            playback.queue().firstOrNull()?.asNeighbor()
        } catch (e: IOException) {
            Log.w("AppViewModel", "다음 곡을 미리 받지 못했습니다: ${e.message}")
            null
        }
    }

    init {
        viewModelScope.launch {
            auth.isLoggedIn.collect { isLoggedIn ->
                detail = null
                if (isLoggedIn) {
                    playlists.reload()
                    liked.reload()
                }
            }
        }
    }

    private fun trackList(isLikedList: Boolean = false, fetch: suspend (Int) -> Page<Track>) =
        PagedList(viewModelScope, fetch) { loaded ->
            val uris = loaded.map { it.uri }
            if (isLikedList) playback.markLiked(uris) else orNotify { playback.loadLiked(uris) }
        }

    val canGoBack: Boolean get() = detail != null || tab != Tab.HOME

    fun goBack() {
        if (detail != null) detail = null else tab = Tab.HOME
    }

    fun selectTab(next: Tab) {
        detail = null
        tab = next
    }

    fun openSettings() {
        detail = Detail.Settings
    }

    fun openLiked() {
        detail = Detail.Collection(null, liked)
    }

    /** 홈을 열 때마다 새로 받는다. 실패하면 그 칸만 비우고 나머지는 보여 준다. */
    suspend fun loadHome() {
        // 같은 곡을 여러 번 들었으면 가장 최근 것만 남긴다.
        orNotify { graph.api.recentTracks() }?.let { recentTracks = it.distinctBy(Track::uri) }
        if (topTracks.isEmpty()) orNotify { graph.api.topTracks() }?.let { topTracks = it }
    }

    fun openPlaylist(playlist: Playlist) {
        val tracks = trackList { offset ->
            graph.api.playlistTracks(playlist.id, offset)
                .let { page -> Page(page.items.map { it?.content }, page.next, page.total) }
        }
        tracks.loadMore()
        detail = Detail.Collection(playlist, tracks)
    }

    /** 입력이 잠깐 멈추면 찾는다. 글자마다 요청하면 한도에 금방 걸린다. */
    fun search(text: String) {
        query = text
        searchJob?.cancel()
        searchResults?.cancel()
        if (text.isBlank()) {
            searchResults = null
            return
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DELAY_MS)
            searchResults = trackList { offset ->
                val page = graph.api.searchTracks(text.trim(), offset)
                if (offset + SpotifyApi.SEARCH_PAGE_SIZE >= MAX_SEARCH_RESULTS) page.copy(next = null) else page
            }.also { it.loadMore() }
        }
    }

    fun play(tracks: List<Track>, index: Int, contextUri: String? = null) =
        launch { playback.play(tracks, index, contextUri) }

    /** 셔플이면 불러온 곡 중 아무 곡에서나 시작한다. */
    fun playCollection(tracks: List<Track>, contextUri: String?, shuffle: Boolean) = launch {
        val start = if (shuffle) tracks.indices.random() else 0
        playback.play(tracks, start, contextUri, shuffle)
    }

    fun togglePlay() = launch { playback.togglePlay() }
    fun next() = launch { playback.next() }
    fun previous() = launch { playback.previous() }
    fun previousTrack() = launch { playback.previousTrack() }
    fun seek(positionMs: Long) = launch { playback.seek(positionMs) }
    fun toggleShuffle() = launch { playback.toggleShuffle() }
    fun cycleRepeat() = launch { playback.cycleRepeat() }
    fun toggleLike(uri: String) = launch { playback.toggleLike(uri) }
    fun transferTo(device: Device) = launch { playback.transferTo(device) }

    /** 실패하면 안내를 띄우고 null 을 돌려준다. */
    suspend fun devices(): List<Device>? = orNotify { playback.devices() }

    suspend fun queue(): List<Track>? = orNotify { playback.queue() }

    fun finishLogin(code: String?, state: String?, error: String?) = launch {
        orNotify { auth.finishLogin(code, state, error) }
    }

    private suspend fun <T> orNotify(block: suspend () -> T): T? = try {
        block()
    } catch (e: IOException) {
        playback.notify(e)
        null
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private companion object {
        const val SEARCH_DELAY_MS = 500L
        const val MAX_SEARCH_RESULTS = 200
    }
}
