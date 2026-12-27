package app.otolune.library

import android.util.Log
import app.otolune.reading.PronunciationStore
import app.otolune.spotify.Page
import app.otolune.spotify.Track
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 곡을 가져올 곳. 좋아요 표시한 곡이나 플레이리스트 하나다. version 이 달라지면 다시 읽는다. */
class TrackSource(val id: String, val version: String? = null, val fetch: suspend (offset: Int) -> Page<Track>)

/**
 * 좋아요 표시한 곡과 내 플레이리스트에서 발음으로 곡을 찾고, 곡이 어디에 담겼는지 안다. Spotify 검색은 발음을 모른다.
 * 곡 정보는 메모리에만 두며 앱을 끄면 사라진다.
 */
class LibraryIndex(
    private val pronunciation: PronunciationStore,
    private val pageGapMs: Long = PAGE_GAP_MS,
) {
    private class Entry(val track: Track, val titles: List<String>, val artists: List<String>)

    private val loading = Mutex()

    /** 곡을 더하는 일과 발음을 다시 만드는 일이 겹치면 한쪽이 사라진다. */
    private val editing = Mutex()
    private val _loaded = MutableStateFlow<Map<String, String?>>(emptyMap())
    private val _members = MutableStateFlow<Map<String, List<Track>>>(emptyMap())
    private val entries = MutableStateFlow<Map<String, Entry>>(emptyMap())
    private var keysRevision = pronunciation.revision.value
    private val _size = MutableStateFlow(0)

    /** 지금까지 읽은 곡 수. 늘어나면 다시 찾아 볼 때다. */
    val size: StateFlow<Int> = _size.asStateFlow()

    /** 끝까지 읽은 곳과 그때의 version. */
    val loaded: StateFlow<Map<String, String?>> = _loaded.asStateFlow()

    /** 곳마다 담긴 곡. 읽는 중이면 읽은 만큼만 있다. */
    val members: StateFlow<Map<String, List<Track>>> = _members.asStateFlow()

    fun contains(sourceId: String, track: Track): Boolean = _members.value[sourceId].orEmpty().any(track::isSameSong)

    /** 앱에서 직접 바꾼 것은 다시 읽지 않고 옮긴다. */
    fun added(sourceId: String, tracks: List<Track>) = edit(sourceId) { it + tracks }

    fun removed(sourceId: String, uris: Collection<String>) = edit(sourceId) { list -> list.filterNot { it.uri in uris } }

    private fun edit(sourceId: String, change: (List<Track>) -> List<Track>) =
        _members.update { all -> all[sourceId]?.let { all + (sourceId to change(it)) } ?: all }

    /** 아직 읽지 않은 곳만 읽고, 모두 읽었는지 돌려준다. 중간에 실패하면 다음에 부를 때 그곳부터 다시 읽는다. */
    suspend fun load(sources: List<TrackSource>): Boolean = sources.all { source ->
        // 한 곳씩 잠가, 급한 곳이 전부 끝날 때까지 기다리지 않게 한다.
        loading.withLock { isLoaded(source) || tryLoad(source) }
    }

    private fun isLoaded(source: TrackSource) = source.id in _loaded.value && _loaded.value[source.id] == source.version

    private suspend fun tryLoad(source: TrackSource): Boolean = try {
        loadAll(source)
        _loaded.update { it + (source.id to source.version) }
        true
    } catch (e: IOException) {
        Log.w(TAG, "보관함을 모두 읽지 못했습니다: ${e.message}")
        false
    }

    private suspend fun loadAll(source: TrackSource) {
        var offset = 0
        _loaded.update { it - source.id }
        _members.update { it + (source.id to emptyList()) }
        while (true) {
            val page = source.fetch(offset)
            val tracks = page.items.filterNotNull().filterNot { it.isLocal }
            added(source.id, tracks)
            add(tracks)
            offset += page.items.size
            if (page.next == null || page.items.isEmpty()) return
            // 요청 한도에 걸려 화면의 다른 요청까지 막히지 않게 한다.
            delay(pageGapMs)
        }
    }

    private suspend fun add(tracks: List<Track>) = withContext(Dispatchers.Default) {
        editing.withLock {
            val added = tracks.filter { it.uri !in entries.value }.associate { it.uri to entryOf(it) }
            entries.value += added
            _size.value = entries.value.size
        }
    }

    private suspend fun entryOf(track: Track) = Entry(track, keysOf(track.name), track.artists.flatMap { keysOf(it.name) })

    private suspend fun keysOf(name: String): List<String> =
        (pronunciation.allReadings(name) + name).map(::searchKey).filter { it.isNotEmpty() }.distinct()

    /** 제목이 그 말로 시작하는 곡, 제목에 든 곡, 가수 이름에 든 곡 순서다. */
    suspend fun find(query: String, limit: Int): List<Track> = withContext(Dispatchers.Default) {
        val key = searchKey(query)
        if (key.length < MIN_KEY) return@withContext emptyList()
        refreshKeys()
        entries.value.values.mapNotNull { entry ->
            val rank = when {
                entry.titles.any { it.startsWith(key) } -> 0
                entry.titles.any { key in it } -> 1
                entry.artists.any { key in it } -> 2
                else -> return@mapNotNull null
            }
            rank to entry.track
        }.sortedBy { it.first }.take(limit).map { it.second }
    }

    /** 발음을 고쳤으면 고친 발음으로도 찾을 수 있게 한다. */
    private suspend fun refreshKeys() = editing.withLock {
        val revision = pronunciation.revision.value
        if (revision == keysRevision) return@withLock
        entries.value = entries.value.mapValues { (_, entry) -> entryOf(entry.track) }
        // 만드는 중에 취소되면 다음에 다시 하도록 끝난 뒤에 적는다.
        keysRevision = revision
    }

    suspend fun clear() = loading.withLock {
        _loaded.value = emptyMap()
        _members.value = emptyMap()
        entries.value = emptyMap()
        _size.value = 0
    }

    private companion object {
        const val TAG = "LibraryIndex"
        const val PAGE_GAP_MS = 250L

        /** 한글은 자모로 세므로 「텐」이 3이다. 한 글자만으로는 너무 많이 나온다. */
        const val MIN_KEY = 2
    }
}
