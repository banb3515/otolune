package app.otolune.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.otolune.Message
import app.otolune.library.moving
import app.otolune.spotify.PlaylistSnapshot
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.Track
import app.otolune.userMessage
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 플레이리스트의 한 자리. 지워진 곡은 track 이 null 이지만 순서를 셀 때 자리를 차지한다. */
data class Slot(val id: String, val track: Track?)

/** 플레이리스트의 순서를 바꾸고 곡을 뺀다. 화면에 먼저 반영하고 Spotify 에는 차례대로 보낸다. */
class PlaylistEditor(
    private val scope: CoroutineScope,
    private val playlistId: String,
    private val api: SpotifyApi,
    private val onError: (IOException) -> Unit,
    /** 곡 수가 달라진 만큼 알린다. */
    private val onCountChanged: (Int) -> Unit,
) {
    var slots by mutableStateOf<List<Slot>>(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Message?>(null)
        private set
    private var beforeDrag: List<Slot>? = null
    private val saving = Mutex()

    /** 지금 화면의 순서가 나온 판. 바꿀 때마다 새 판을 받는다. */
    private var snapshot = PlaylistSnapshot()

    /** 저장에 실패하면 올라간다. 그 뒤에 기다리던 변경은 자리가 어긋나므로 버린다. */
    private var generation = 0

    fun load() {
        if (isLoading) return
        isLoading = true
        error = null
        scope.launch {
            try {
                val current = api.playlistSnapshot(playlistId)
                slots = fetchAll()
                snapshot = current
            } catch (e: IOException) {
                error = e.userMessage()
            }
            isLoading = false
        }
    }

    /** 순서를 옮기려면 모든 자리를 알아야 해서 끝까지 받는다. */
    private suspend fun fetchAll(): List<Slot> {
        val all = mutableListOf<Slot>()
        do {
            val page = api.playlistTracks(playlistId, all.size)
            page.items.forEach { all += Slot(all.size.toString(), it?.content) }
        } while (page.next != null && page.items.isNotEmpty())
        return all
    }

    /** 끄는 동안 화면에서만 옮긴다. */
    fun drag(moved: String, target: String) {
        if (beforeDrag == null) beforeDrag = slots
        val byId = slots.associateBy { it.id }
        slots = slots.map { it.id }.moving(moved, target).mapNotNull(byId::get)
    }

    fun cancelDrag() {
        slots = beforeDrag ?: return
        beforeDrag = null
    }

    fun drop(id: String) {
        val before = beforeDrag ?: return
        beforeDrag = null
        val from = before.indexOfFirst { it.id == id }
        val to = slots.indexOfFirst { it.id == id }
        if (from != to) save { snapshot = api.movePlaylistItem(playlistId, from, to, snapshot) }
    }

    /** 보이는 순서로 한 칸 옮긴다. 끌기 어려운 사람을 위한 접근성 동작이 쓴다. */
    fun step(id: String, by: Int) {
        val shown = slots.filter { it.track != null }.map { it.id }
        val target = shown.getOrNull(shown.indexOf(id) + by) ?: return
        drag(id, target)
        drop(id)
    }

    /** 같은 곡이 몇 번 들어 있는지. */
    fun copiesOf(track: Track): Int = slots.count { it.track?.uri == track.uri }

    /** 같은 곡이 여러 번 들어 있으면 모두 빠진다. */
    fun remove(track: Track) {
        val left = slots.filterNot { it.track?.uri == track.uri }
        val removed = slots.size - left.size
        slots = left
        save {
            snapshot = api.removeFromPlaylist(playlistId, track.uri)
            onCountChanged(-removed)
        }
    }

    fun afterSaving(action: () -> Unit) {
        scope.launch { saving.withLock { action() } }
    }

    private fun save(change: suspend () -> Unit) {
        val asked = generation
        scope.launch {
            saving.withLock {
                if (asked != generation) return@withLock
                try {
                    change()
                } catch (e: IOException) {
                    generation++
                    beforeDrag = null
                    onError(e)
                    load()
                }
            }
        }
    }
}
