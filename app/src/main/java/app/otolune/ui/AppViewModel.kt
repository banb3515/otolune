package app.otolune.ui

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.otolune.App
import app.otolune.Message
import app.otolune.R
import app.otolune.UserException
import app.otolune.library.TrackSource
import app.otolune.playback.NowPlaying
import app.otolune.playback.ResumePoint
import app.otolune.reading.ReadingBackup
import app.otolune.spotify.Album
import app.otolune.spotify.Artist
import app.otolune.spotify.Device
import app.otolune.spotify.Page
import app.otolune.spotify.Playlist
import app.otolune.spotify.PlaylistSize
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.Track
import app.otolune.spotify.named
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.buffer
import okio.source

enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    HOME(R.string.home, R.drawable.ic_tab_home, R.drawable.ic_tab_home_on),
    SEARCH(R.string.search, R.drawable.ic_tab_search, R.drawable.ic_tab_search_on),
    LIBRARY(R.string.library, R.drawable.ic_tab_library, R.drawable.ic_tab_library_on),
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
    val searchHistory = graph.searchHistory
    val updates = graph.updates
    val karaoke = graph.karaoke
    val releases = graph.releases
    val resume = graph.resume

    var tab by mutableStateOf(Tab.HOME)
        private set
    private var details by mutableStateOf<List<Detail>>(emptyList())
    val detail: Detail? get() = details.lastOrNull()
    val depth: Int get() = details.size
    var menu by mutableStateOf<TrackMenu?>(null)

    /** 노래방 번호 창을 연 곡. */
    var karaokeTarget by mutableStateOf<KaraokeTarget?>(null)

    /** 단어별 풀이를 연 제목. */
    var wordsTitle by mutableStateOf<String?>(null)

    /** 플레이리스트에 넣으려고 고르는 중인 곡. */
    var adding by mutableStateOf<PendingAdd?>(null)
    var repeating by mutableStateOf<PendingRepeat?>(null)

    /** 여러 곡을 고르는 중이면 있다. */
    var selection by mutableStateOf<Selection?>(null)
    val libraryIndex = graph.libraryIndex
    private var indexing: Job? = null
    var isIndexing by mutableStateOf(false)
        private set

    /** 새 플레이리스트의 이름을 받는 중이면 있다. */
    var naming by mutableStateOf<NewPlaylist?>(null)
    var removal by mutableStateOf<PendingRemoval?>(null)
    var needsReconnect by mutableStateOf(false)
    private var userId by mutableStateOf<String?>(null)
    private var resolving: Job? = null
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

    /** 내 보관함에서 발음으로 찾은 곡. */
    var libraryMatches by mutableStateOf<List<Track>>(emptyList())
        private set
    private var matchJob: Job? = null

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
        launch(updates::checkDaily)
        viewModelScope.launch {
            auth.isLoggedIn.collect { isLoggedIn ->
                details = emptyList()
                userId = null
                selection = null
                indexing?.cancel()
                graph.libraryIndex.clear()
                if (isLoggedIn) {
                    playlists.reload()
                    liked.reload()
                    launch { orNotify(::loadUserId) }
                    launch { orNotify(graph.copyRemover::finishPending) }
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
        if (selection != null) {
            selection = null
            return
        }
        val closed = detail
        if (closed == null) {
            tab = Tab.HOME
            return
        }
        details = details.dropLast(1)
        val below = detail
        // 고친 내용이 모두 저장된 뒤에 원래 목록을 다시 받는다.
        if (closed is Detail.PlaylistEdit && below is Detail.Collection) {
            closed.editor.afterSaving { below.tracks.reload() }
        }
    }

    fun selectTab(next: Tab) {
        selection = null
        details = emptyList()
        tab = next
    }

    /** 재생 화면에서 열어도 보이도록 재생 화면은 내린다. */
    private fun open(next: Detail) {
        isPlayerOpen = false
        selection = null
        if (detail?.key != next.key) details = details + next
    }

    fun openSettings() = open(Detail.Settings)

    fun openLiked() = open(Detail.Collection(null, liked))

    fun openAlbum(album: Album) {
        val id = album.id ?: return
        val tracks = trackList { offset ->
            graph.api.albumTracks(id, offset).let { page -> page.copy(items = page.items.map { it?.copy(album = album) }) }
        }
        tracks.loadMore()
        open(Detail.AlbumPage(album, tracks))
    }

    fun openArtist(artist: Artist) {
        val id = artist.id ?: return
        val page = Detail.ArtistPage(artist, PagedList(viewModelScope, { graph.api.artistAlbums(id, it) }))
        page.albums.loadMore()
        open(page)
        launch { orNotify { graph.api.artist(id) }?.let { page.artist = it } }
    }

    /** 재생 중인 곡은 앨범과 아티스트의 id 를 몰라 따로 받는다. */
    suspend fun fullTrack(track: Track): Track {
        if (track.album?.id != null || !track.uri.startsWith(TRACK_URI)) return track
        return orNotify { graph.api.track(track.uri.removePrefix(TRACK_URI)) } ?: track
    }

    /** 재생 화면의 앨범 이름을 눌렀을 때. */
    fun openAlbumOf(track: Track) = resolve(track) { full -> full.album?.let(::openAlbum) }

    /** 재생 화면의 가수 이름을 눌렀을 때. */
    fun openArtistOf(track: Track, name: String) = resolve(track) { full -> full.artists.named(name)?.let(::openArtist) }

    /** id 를 받는 동안 다시 눌러도 한 번만 연다. */
    private fun resolve(track: Track, open: (Track) -> Unit) {
        if (resolving?.isActive == true) return
        resolving = viewModelScope.launch { open(fullTrack(track)) }
    }

    fun canEdit(playlist: Playlist): Boolean =
        playlist.isCollaborative || (userId != null && playlist.owner?.id == userId)

    val editablePlaylists: List<Playlist> get() = playlists.items.filter(::canEdit)

    /** 예전 판에서 로그인해 권한이 없으면 다시 연결하도록 안내한다. */
    private fun withEditPermission(action: () -> Unit) {
        if (auth.canEditPlaylists) action() else needsReconnect = true
    }

    fun openPlaylistEditor(playlist: Playlist) = withEditPermission {
        val editor = PlaylistEditor(viewModelScope, playlist.id, graph.api, graph.copyRemover, playback::notify) { count, uris ->
            changeCount(playlist.id, -count)
            libraryIndex.removed(playlist.id, uris)
        }
        editor.load()
        open(Detail.PlaylistEdit(playlist, editor))
    }

    private suspend fun loadUserId() {
        if (userId == null) userId = graph.api.profile().id
    }

    fun choosePlaylistFor(add: PendingAdd) = withEditPermission {
        refreshLibraryIndex()
        if (add.from == null) {
            adding = add
            return@withEditPermission
        }
        launch {
            val copies = copiesIn(add.from, add.tracks) ?: return@launch
            // 옮기면 원래 자리의 같은 곡이 모두 빠진다.
            if (copies > add.tracks.size) removal = PendingRemoval(add.tracks, copies) { adding = add } else adding = add
        }
    }

    /** 끝까지 읽어야 답할 수 있는 일 앞에 부른다. 읽지 못하면 안내하고 false 다. */
    private suspend fun ensureIndexed(playlist: Playlist): Boolean {
        if (playlist.id in libraryIndex.loaded.value) return true
        playback.announce(Message(R.string.playlists_checking))
        val isLoaded = libraryIndex.load(listOf(sourceOf(playlist)))
        if (!isLoaded) playback.announce(Message(R.string.playlists_check_failed))
        return isLoaded
    }

    /** 고른 곡이 차지한 자리의 수. 목록을 다 내리지 않았으면 끝까지 읽어서 센다. */
    private suspend fun copiesIn(source: Detail.Collection, tracks: List<Track>): Int? {
        val uris = tracks.map { it.uri }.toSet()
        if (!source.tracks.hasMore) return source.tracks.items.count { it.uri in uris }
        val playlist = source.playlist ?: return null
        if (!ensureIndexed(playlist)) return null
        return libraryIndex.members.value[playlist.id].orEmpty().count { it.uri in uris }
    }

    private fun sourceOf(playlist: Playlist) = TrackSource(playlist.id, playlist.snapshotId) { offset -> playlistPage(playlist.id, offset) }

    fun nameNewPlaylist(add: PendingAdd? = null) = withEditPermission { naming = NewPlaylist(add) }

    fun createPlaylist(name: String, add: PendingAdd?) = launch {
        val created = orNotify { graph.api.createPlaylist(name) } ?: return@launch
        playlists.edit { listOf(created) + it }
        if (add != null) addTo(created, add, add.tracks)
    }

    /** 이미 있는 곡이 있으면 먼저 묻는다. */
    fun addToPlaylist(playlist: Playlist, add: PendingAdd) = launch {
        if (!ensureIndexed(playlist)) return@launch
        val fresh = add.tracks.filterNot { libraryIndex.contains(playlist.id, it) }
        if (fresh.size == add.tracks.size) confirmAdd(playlist, add, fresh) else repeating = PendingRepeat(playlist, add, fresh)
    }

    /** 옮기는 곡은 모두 원래 자리에서 빠지고, tracks 만 새로 들어간다. */
    fun confirmAdd(playlist: Playlist, add: PendingAdd, tracks: List<Track>) = launch { addTo(playlist, add, tracks) }

    private suspend fun addTo(playlist: Playlist, add: PendingAdd, tracks: List<Track>) {
        if (tracks.isNotEmpty()) {
            orNotify { graph.api.addToPlaylist(playlist.id, tracks.map { it.uri }) } ?: return
            changeCount(playlist.id, tracks.size)
            libraryIndex.added(playlist.id, tracks)
        }
        selection = null
        val from = add.from
        if (from == null) {
            playback.announce(Message(R.string.playlist_added, playlist.name))
        } else if (removeAll(from, add.tracks)) {
            playback.announce(Message(R.string.playlist_moved, playlist.name))
        }
    }

    fun removeFromPlaylist(source: Detail.Collection, tracks: List<Track>) = withEditPermission {
        launch {
            val copies = copiesIn(source, tracks) ?: return@launch
            confirmRemoval(tracks, copies) {
                launch {
                    if (!removeAll(source, tracks)) return@launch
                    selection = null
                    playback.announce(Message(R.string.playlist_removed, source.playlist?.name.orEmpty()))
                }
            }
        }
    }

    /** Spotify 는 같은 곡을 하나만 뺄 수 없다. 여러 자리가 빠지면 먼저 묻는다. */
    fun confirmRemoval(tracks: List<Track>, copies: Int, remove: () -> Unit) {
        if (copies > 1) removal = PendingRemoval(tracks, copies, remove) else remove()
    }

    private suspend fun removeAll(source: Detail.Collection, tracks: List<Track>): Boolean {
        val playlist = source.playlist ?: return false
        val uris = tracks.map { it.uri }.toSet()
        val copies = copiesIn(source, tracks) ?: return false
        orNotify { graph.api.removeFromPlaylist(playlist.id, uris.toList()) } ?: return false
        changeCount(playlist.id, -copies)
        source.tracks.edit { list -> list.filterNot { it.uri in uris } }
        libraryIndex.removed(playlist.id, uris)
        return true
    }

    private fun changeCount(playlistId: String, change: Int) = playlists.edit { list ->
        list.map { if (it.id == playlistId) it.copy(items = PlaylistSize(((it.trackCount ?: 0) + change).coerceAtLeast(0))) else it }
    }

    fun watchReleases(artist: Artist) = launch {
        orNotify { releases.watch(artist) } ?: return@launch
        playback.announce(Message(R.string.releases_on, artist.name))
    }

    fun warnNotificationsBlocked() = playback.announce(Message(R.string.releases_blocked))

    fun addToQueue(track: Track) = launch { playback.addToQueue(track) }

    /** 홈을 열 때마다 새로 받는다. 실패하면 그 칸만 비우고 나머지는 보여 준다. */
    suspend fun loadHome() {
        // 같은 곡을 여러 번 들었으면 가장 최근 것만 남긴다.
        orNotify { graph.api.recentTracks() }?.let { recentTracks = it.distinctBy(Track::uri) }
        if (topTracks.isEmpty()) orNotify { graph.api.topTracks() }?.let { topTracks = it }
    }

    fun openPlaylist(playlist: Playlist) {
        val tracks = trackList { offset -> playlistPage(playlist.id, offset) }
        tracks.loadMore()
        open(Detail.Collection(playlist, tracks))
    }

    /** 입력이 잠깐 멈추면 찾는다. 글자마다 요청하면 한도에 금방 걸린다. */
    fun search(text: String) {
        query = text
        searchJob?.cancel()
        searchResults?.cancel()
        if (text.isBlank()) {
            searchResults = null
            matchJob?.cancel()
            libraryMatches = emptyList()
            return
        }
        matchJob?.cancel()
        // 보관함을 읽는 동안에는 읽은 만큼씩 결과가 늘어난다.
        matchJob = viewModelScope.launch {
            graph.libraryIndex.size.collectLatest { libraryMatches = graph.libraryIndex.find(text, MAX_MATCHES) }
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DELAY_MS)
            searchResults = trackList { offset ->
                val page = graph.api.searchTracks(text.trim(), offset)
                if (offset + SpotifyApi.SEARCH_PAGE_SIZE >= MAX_SEARCH_RESULTS) page.copy(next = null) else page
            }.also { it.loadMore() }
        }
    }

    /** 말한 곡이 보관함에 확실히 있으면 바로 틀고, 아니면 닮은 곡을 보여 준다. heard 는 받아쓰기의 후보들이다. */
    fun searchByVoice(heard: List<String>) {
        val text = heard.firstOrNull { it.isNotBlank() } ?: return
        search(text)
        searchHistory.add(text)
        matchJob?.cancel()
        matchJob = viewModelScope.launch {
            // 보관함을 읽는 중이라 늦게 찾았으면, 화면을 보고 있을 때 갑자기 틀지 않는다.
            val latest = SystemClock.elapsedRealtime() + VOICE_PLAY_WINDOW_MS
            var isDecided = false
            // 곡이 늘 때마다 처음부터 다시 찾으면 큰 보관함에서는 끝나지 않아, 찾던 것을 마치고 다시 찾는다.
            libraryIndex.size.collect {
                val found = libraryIndex.hear(heard, MAX_MATCHES)
                libraryMatches = found.map { it.track }
                val best = found.firstOrNull { it.isSure }?.track
                if (isDecided || best == null || SystemClock.elapsedRealtime() > latest) return@collect
                isDecided = true
                playback.announce(Message(R.string.voice_playing, best.name))
                play(listOf(best), 0)
            }
        }
    }

    fun warnNoVoice() = playback.announce(Message(R.string.voice_unavailable))

    fun resume(point: ResumePoint) = launch {
        var next: ResumePoint? = point
        while (next != null) {
            if (playback.resume(next)) return@launch
            resume.remove(next)
            next = resume.points.value[point.contextUri]
        }
        playback.announce(Message(R.string.resume_gone))
    }

    /** 검색 화면을 열어 둔 동안 보관함의 곡을 읽는다. 남이 만든 플레이리스트의 곡은 Spotify 가 주지 않는다. */
    suspend fun loadLibraryIndex() {
        if (!auth.isLoggedIn.value) return
        orNotify(::loadUserId) ?: return
        val likedSongs = TrackSource(LIKED) { offset ->
            graph.api.likedTracks(offset).let { page -> Page(page.items.map { it?.track }, page.next, page.total) }
        }
        libraryIndex.load(editablePlaylists.map(::sourceOf) + likedSongs)
    }

    /** 곡이 어느 플레이리스트에 담겼는지 보여 줄 때 부른다. 이미 읽은 곳은 다시 읽지 않는다. */
    fun refreshLibraryIndex() {
        if (indexing?.isActive == true) return
        indexing = viewModelScope.launch {
            isIndexing = true
            try {
                while (playlists.hasMore && playlists.error == null) {
                    playlists.loadMore()
                    snapshotFlow { playlists.isLoading }.first { !it }
                }
                loadLibraryIndex()
            } finally {
                isIndexing = false
            }
        }
    }

    private suspend fun playlistPage(id: String, offset: Int): Page<Track> =
        graph.api.playlistTracks(id, offset).let { page -> Page(page.items.map { it?.content }, page.next, page.total) }

    fun exportReadings(file: Uri) = launch {
        val edits = pronunciation.edits()
        withFile { resolver -> resolver.openOutputStream(file, "wt")?.use { it.write(ReadingBackup.encode(edits).toByteArray()) } } ?: return@launch
        playback.announce(Message(R.string.backup_exported, edits.size))
    }

    fun importReadings(file: Uri) = launch {
        val bytes = withFile { resolver ->
            // 한도보다 1바이트 더 읽어 보아, 큰 파일을 다 읽지 않고도 넘쳤는지 안다.
            resolver.openInputStream(file)?.source()?.buffer()?.use {
                it.request(ReadingBackup.MAX_BYTES + 1L)
                it.buffer.readByteArray()
            }
        } ?: return@launch
        val readings = orNotify {
            if (bytes.size > ReadingBackup.MAX_BYTES) throw UserException(Message(R.string.backup_invalid))
            ReadingBackup.decode(bytes.decodeToString())
        } ?: return@launch
        pronunciation.restore(readings)
        playback.announce(Message(R.string.backup_imported, readings.size))
    }

    /** 파일 앱이 돌려준 주소라서 어떤 오류든 날 수 있다. 실패하면 안내하고 null 이다. */
    private suspend fun <T : Any> withFile(block: (ContentResolver) -> T?): T? = orNotify {
        try {
            withContext(Dispatchers.IO) { block(getApplication<Application>().contentResolver) }
                ?: throw UserException(Message(R.string.backup_failed))
        } catch (e: CancellationException) {
            throw e
        } catch (e: UserException) {
            throw e
        } catch (e: Exception) {
            throw UserException(Message(R.string.backup_failed), e)
        }
    }

    fun play(tracks: List<Track>, index: Int, contextUri: String? = null) =
        launch { playback.play(tracks, index, contextUri) }

    /** 셔플이면 불러온 곡 중 아무 곡에서나 시작한다. */
    fun playCollection(tracks: List<Track>, contextUri: String?, shuffle: Boolean) = launch {
        val start = if (shuffle) tracks.indices.random() else 0
        playback.play(tracks, start, contextUri, shuffle)
    }

    fun playLiked() = launch { playback.playLiked() }

    fun checkForUpdate() = launch {
        val found = orNotify { updates.check() to Unit } ?: return@launch
        if (found.first == null) playback.announce(Message(R.string.update_none))
    }

    fun togglePlay() = launch { playback.togglePlay() }
    fun next() = launch { playback.next() }
    fun previous() = launch { playback.previous() }
    fun previousTrack() = launch { playback.previousTrack() }
    fun seek(positionMs: Long) = launch { playback.seek(positionMs) }
    fun toggleShuffle() = launch { playback.toggleShuffle() }
    fun cycleRepeat() = launch { playback.cycleRepeat() }
    fun toggleLike(uri: String) = launch { playback.toggleLike(uri) }
    fun setVolume(device: Device, percent: Int) = launch { playback.setVolume(device, percent) }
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
        const val TRACK_URI = "spotify:track:"
        const val LIKED = "liked"
        const val SEARCH_DELAY_MS = 500L
        const val MAX_MATCHES = 8
        const val VOICE_PLAY_WINDOW_MS = 5_000L
        const val MAX_SEARCH_RESULTS = 200
    }
}
