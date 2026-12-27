package app.otolune.release

import android.util.Log
import app.otolune.Settings
import app.otolune.spotify.Album
import app.otolune.spotify.Artist
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 신곡 알림을 켠 가수. seen 은 이미 본 앨범과 싱글의 id 다. */
@Serializable
data class WatchedArtist(val id: String, val name: String, val seen: List<String> = emptyList())

data class NewRelease(val artist: String, val album: Album)

/** 고른 가수의 새 앨범과 싱글을 찾는다. 가수 목록은 이 휴대폰에만 둔다. */
class ReleaseWatcher(
    private val settings: Settings,
    private val today: () -> LocalDate = LocalDate::now,
    /** 앨범이나 싱글을 최근 것부터 준다. */
    private val fetch: suspend (artistId: String, group: String) -> List<Album>,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _artists = MutableStateFlow(stored())
    val artists: StateFlow<List<WatchedArtist>> = _artists.asStateFlow()

    /** 지금 있는 앨범은 이미 본 것으로 친다. */
    suspend fun watch(artist: Artist) {
        val id = artist.id ?: return
        val seen = releases(id).mapNotNull { it.id }
        edit { list -> list.filterNot { it.id == id } + WatchedArtist(id, artist.name, seen) }
    }

    fun unwatch(id: String) = edit { list -> list.filterNot { it.id == id } }

    /** 지난번에 없던 앨범과 싱글마다 onRelease 를 부른다. 도중에 멈춰도 놓치지 않도록, 알린 뒤에 본 것으로 적는다. */
    suspend fun check(onRelease: suspend (NewRelease) -> Unit) = _artists.value.forEach { artist ->
        val latest = try {
            releases(artist.id)
        } catch (e: IOException) {
            Log.w(TAG, "새 앨범을 확인하지 못했습니다: ${e.message}")
            return@forEach
        }
        latest.filter { it.id !in artist.seen && isRecent(it) }.distinctBy { it.name.lowercase() }
            .forEach { onRelease(NewRelease(artist.name, it)) }
        val seen = (latest.mapNotNull { it.id } + artist.seen).distinct().take(MAX_SEEN)
        // 확인하는 사이에 알림을 끈 가수는 되살리지 않는다.
        edit { list -> list.map { if (it.id == artist.id) it.copy(seen = seen) else it } }
    }

    private suspend fun releases(artistId: String): List<Album> = GROUPS.flatMap { fetch(artistId, it) }

    /** 옛 앨범이 뒤늦게 등록된 것은 신곡이 아니다. 날짜가 연도뿐이면 옛 앨범이다. */
    private fun isRecent(album: Album): Boolean = try {
        LocalDate.parse(album.releaseDate.orEmpty()) >= today().minusDays(RECENT_DAYS)
    } catch (_: DateTimeParseException) {
        false
    }

    @Synchronized
    private fun edit(change: (List<WatchedArtist>) -> List<WatchedArtist>) {
        val next = change(_artists.value)
        settings.put(mapOf(ARTISTS to json.encodeToString(next).takeIf { next.isNotEmpty() }))
        _artists.value = next
    }

    private fun stored(): List<WatchedArtist> = try {
        settings[ARTISTS]?.let { json.decodeFromString<List<WatchedArtist>>(it) }.orEmpty()
    } catch (e: SerializationException) {
        Log.w(TAG, "저장한 가수 목록을 읽지 못했습니다.", e)
        emptyList()
    }

    private companion object {
        const val TAG = "Releases"
        const val ARTISTS = "artists"
        val GROUPS = listOf("album", "single")
        const val RECENT_DAYS = 30L
        const val MAX_SEEN = 200
    }
}
