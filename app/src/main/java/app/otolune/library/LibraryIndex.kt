package app.otolune.library

import android.util.Log
import app.otolune.reading.PronunciationStore
import app.otolune.spotify.Page
import app.otolune.spotify.Track
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 곡을 가져올 곳. 좋아요 표시한 곡이나 플레이리스트 하나다. version 이 달라지면 다시 읽는다. */
class TrackSource(val id: String, val version: String? = null, val fetch: suspend (offset: Int) -> Page<Track>)

/** 들은 말과 닮은 곡. isSure 면 물어보지 않고 틀어도 될 만큼 닮았다. */
data class HeardTrack(val track: Track, val isSure: Boolean)

/**
 * 좋아요 표시한 곡과 내 플레이리스트에서 발음으로 곡을 찾고, 곡이 어디에 담겼는지 안다. Spotify 검색은 발음을 모른다.
 * 곡 정보는 메모리에만 두며 앱을 끄면 사라진다.
 */
class LibraryIndex(
    private val pronunciation: PronunciationStore,
    private val pageGapMs: Long = PAGE_GAP_MS,
) {
    private class Entry(val track: Track, val titles: List<String>, val artists: List<String>, val shortTitle: String)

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

    private suspend fun entryOf(track: Track) = Entry(
        track,
        titles = keysOf(track.name),
        artists = track.artists.flatMap { keysOf(it.name) },
        shortTitle = searchKey(track.name.split(" - ", " (").first()),
    )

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

    /** 말로 찾는다. 받아쓰기는 조금씩 틀리므로 닮은 곡을 닮은 순서로 준다. heard 는 받아쓰기의 후보들이다. */
    suspend fun hear(heard: List<String>, limit: Int): List<HeardTrack> = withContext(Dispatchers.Default) {
        refreshKeys()
        val keys = heard.flatMap { keysOf(it) }.filter { it.length >= MIN_KEY }.distinct()
        val found = entries.value.values.mapNotNull { entry ->
            ensureActive()
            val score = keys.maxOfOrNull { scoreOf(entry, it) } ?: return@mapNotNull null
            if (score >= SIMILAR) score to entry.track else null
        }.sortedByDescending { it.first }
        // 비슷하게 닮은 다른 곡이 있으면 어느 곡인지 모르므로 고르게 한다.
        val best = found.firstOrNull()?.takeIf { (score, track) ->
            score >= SURE && found.none { (other, rival) -> other > score - MARGIN && !rival.isSameSong(track) }
        }
        found.take(limit).map { (_, track) -> HeardTrack(track, isSure = track === best?.second) }
    }

    private fun scoreOf(entry: Entry, heard: String): Double {
        val titles = entry.titles + entry.shortTitle
        val title = titles.maxOf { likeness(it, heard) }
        val artist = entry.artists.maxOfOrNull { likeness(it, heard) } ?: 0.0
        return maxOf(title, bothScore(titles, entry.artists, heard), if (artist >= SURE) SIMILAR else 0.0)
    }

    /** 「요아소비 요루니 카케루」처럼 가수와 제목을 함께 말한 경우. 말한 것에서 제목이 길수록 맞는 곡이다. */
    private fun bothScore(titles: List<String>, artists: List<String>, heard: String): Double {
        if (artists.none { it.length >= MIN_PART && it in heard }) return 0.0
        val title = titles.filter { it.length >= MIN_PART && it in heard }.maxOfOrNull { it.length } ?: return 0.0
        return SURE + (1 - SURE) * title / heard.length
    }

    /** 길이가 많이 다르면 닮을 수 없으므로 세지 않는다. */
    private fun likeness(a: String, b: String): Double =
        if (minOf(a.length, b.length) < maxOf(a.length, b.length) * SIMILAR) 0.0 else similarity(a, b)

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

        /** 들은 말 속에서 제목이나 가수로 볼 가장 짧은 길이. */
        const val MIN_PART = 4
        const val SIMILAR = 0.65
        const val SURE = 0.85
        const val MARGIN = 0.02
    }
}
