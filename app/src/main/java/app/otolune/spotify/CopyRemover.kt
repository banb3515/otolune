package app.otolune.spotify

import android.util.Log
import app.otolune.Settings
import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** 다시 넣어야 하는 곡. position 은 그 곡이 빠진 목록에서 센 자리다. */
@Serializable
data class PendingRestore(val playlistId: String, val uri: String, val name: String, val position: Int)

/**
 * 여러 번 담긴 곡을 하나만 남긴다.
 *
 * Spotify 는 주소가 같은 곡을 모두 빼므로, 뺀 뒤 하나를 다시 넣는다. 그 사이에 연결이 끊기거나 앱이 꺼져도
 * 곡이 사라지지 않도록, 빼기 전에 적어 두고 다시 넣은 뒤에 지운다.
 */
class CopyRemover(
    private val api: SpotifyApi,
    private val settings: Settings,
    private val retryWaitsMs: List<Long> = listOf(1_000, 5_000, 15_000),
) {
    /** 정리하는 동안에는 곡이 잠시 빠져 있어, 그때 목록을 읽거나 고치지 않게 한다. */
    private val working = Mutex()

    suspend fun <T> whenIdle(block: suspend () -> T): T = working.withLock { block() }

    /** 적어 둘 자리가 하나라, 지난번에 못 넣은 곡부터 넣는다. 그 곡을 넣지 못하면 새로 빼지 않는다. */
    suspend fun <T> whileCleaning(block: suspend () -> T): T = working.withLock {
        restorePending()
        block()
    }

    /** whileCleaning 안에서 부른다. 화면을 떠나도 끝까지 마친다. 다시 넣지 못하면 적어 둔 채로 오류를 던진다. */
    suspend fun keepOne(song: PendingRestore): PlaylistSnapshot = withContext(NonCancellable) {
        settings.put(mapOf(PENDING to SpotifyJson.encodeToString(song)))
        var isRemoved = true
        try {
            api.removeFromPlaylist(song.playlistId, listOf(song.uri))
        } catch (e: SpotifyException) {
            // Spotify 가 거절했으므로 곡은 그대로 있다.
            settings.put(mapOf(PENDING to null))
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "빠졌는지 알 수 없어 확인합니다: ${e.message}")
            isRemoved = false
        }
        restore(song, isRemoved)
    }

    /** 지난번에 끝내지 못한 곡이 있으면 다시 넣는다. */
    suspend fun finishPending() = working.withLock { restorePending() }

    private suspend fun restorePending() {
        val song = settings[PENDING]?.let { runCatching { SpotifyJson.decodeFromString<PendingRestore>(it) }.getOrNull() } ?: return
        withContext(NonCancellable) { restore(song, isRemoved = false) }
    }

    private suspend fun restore(song: PendingRestore, isRemoved: Boolean): PlaylistSnapshot {
        var isKnownMissing = isRemoved
        for (waitMs in retryWaitsMs + null) {
            try {
                val size = if (isKnownMissing) null else sizeIfMissing(song)
                val snapshot = when {
                    isKnownMissing -> api.insertIntoPlaylist(song.playlistId, song.uri, song.position)
                    size != null -> api.insertIntoPlaylist(song.playlistId, song.uri, song.position.coerceAtMost(size))
                    else -> api.playlistSnapshot(song.playlistId)
                }
                settings.put(mapOf(PENDING to null))
                return snapshot
            } catch (e: IOException) {
                if ((e as? SpotifyException)?.status == SpotifyApi.HTTP_NOT_FOUND) settings.put(mapOf(PENDING to null))
                if (waitMs == null || settings[PENDING] == null) throw e
                Log.w(TAG, "다시 넣지 못해 잠시 뒤 시도합니다: ${e.message}")
                // 넣었는데 응답만 못 받았을 수 있다.
                isKnownMissing = false
                delay(maxOf(waitMs, api.blockedForMs))
            }
        }
        error("마지막 시도는 돌려주거나 던진다.")
    }

    /** 곡이 없으면 목록의 길이를, 있으면 null 을 돌려준다. */
    private suspend fun sizeIfMissing(song: PendingRestore): Int? {
        var offset = 0
        while (true) {
            val page = api.playlistTracks(song.playlistId, offset)
            if (page.items.any { it?.content?.uri == song.uri }) return null
            offset += page.items.size
            if (page.next == null || page.items.isEmpty()) return offset
        }
    }

    private companion object {
        const val TAG = "CopyRemover"
        const val PENDING = "pending"
    }
}
