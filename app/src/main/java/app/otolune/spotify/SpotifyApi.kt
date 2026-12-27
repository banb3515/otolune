package app.otolune.spotify

import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class SpotifyException(val status: Int, val reason: String?, message: String) : IOException(message)

class SpotifyApi(
    private val auth: SpotifyAuth,
    private val http: OkHttpClient,
    private val baseUrl: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val blockedUntil = AtomicLong(0)

    suspend fun playlists(offset: Int): Page<Playlist> =
        get("/me/playlists", "limit" to PAGE_SIZE, "offset" to offset) ?: Page()

    suspend fun playlistTracks(playlistId: String, offset: Int): Page<PlaylistEntry> =
        get("/playlists/$playlistId/items", "limit" to PAGE_SIZE, "offset" to offset) ?: Page()

    suspend fun likedTracks(offset: Int): Page<SavedTrack> =
        get("/me/tracks", "limit" to PAGE_SIZE, "offset" to offset) ?: Page()

    suspend fun recentTracks(): List<Track> =
        get<Page<SavedTrack>>("/me/player/recently-played", "limit" to PAGE_SIZE)
            ?.items.orEmpty().mapNotNull { it?.track }

    /** 최근 4주 동안 많이 들은 곡. */
    suspend fun topTracks(): List<Track> =
        get<Page<Track>>("/me/top/tracks", "limit" to TOP_TRACKS, "time_range" to "short_term")
            ?.items.orEmpty().filterNotNull()

    suspend fun searchTracks(query: String, offset: Int): Page<Track> =
        get<SearchResult>(
            "/search", "q" to query, "type" to "track", "limit" to SEARCH_PAGE_SIZE, "offset" to offset,
        )?.tracks ?: Page()

    /** 곡마다 좋아요 여부. 한 번에 40곡까지만 물을 수 있어 나눠 보낸다. */
    suspend fun areLiked(uris: List<String>): Map<String, Boolean> =
        uris.distinct().chunked(MAX_LIBRARY_URIS).flatMap { chunk ->
            val flags = get<List<Boolean>>("/me/library/contains", "uris" to chunk.joinToString(",")).orEmpty()
            chunk.zip(flags)
        }.toMap()

    suspend fun setLiked(uri: String, liked: Boolean) {
        send(if (liked) "PUT" else "DELETE", "/me/library", "uris" to uri)
    }

    /** 재생 중인 기기가 없으면 null. */
    suspend fun playback(): PlaybackResponse? = get("/me/player")

    suspend fun devices(): List<Device> = get<DeviceList>("/me/player/devices")?.devices.orEmpty()

    suspend fun queue(): List<Track> = get<QueueResponse>("/me/player/queue")?.queue.orEmpty()

    suspend fun resume(deviceId: String? = null) = play(null, deviceId)

    /** 플레이리스트 안에서 재생한다. 곡이 끝나면 플레이리스트의 다음 곡으로 이어진다. */
    suspend fun playInContext(contextUri: String, trackUri: String, deviceId: String? = null) = play(
        buildJsonObject {
            put("context_uri", contextUri)
            putJsonObject("offset") { put("uri", trackUri) }
        },
        deviceId,
    )

    suspend fun playTracks(uris: List<String>, deviceId: String? = null) = play(
        buildJsonObject { putJsonArray("uris") { uris.take(MAX_PLAY_URIS).forEach { add(it) } } },
        deviceId,
    )

    private suspend fun play(body: JsonObject?, deviceId: String?) {
        send("PUT", "/me/player/play", "device_id" to deviceId, body = body)
    }

    suspend fun pause() {
        send("PUT", "/me/player/pause")
    }

    suspend fun next() {
        send("POST", "/me/player/next")
    }

    suspend fun previous() {
        send("POST", "/me/player/previous")
    }

    suspend fun seek(positionMs: Long) {
        send("PUT", "/me/player/seek", "position_ms" to positionMs)
    }

    suspend fun setShuffle(enabled: Boolean) {
        send("PUT", "/me/player/shuffle", "state" to enabled)
    }

    suspend fun setRepeat(mode: String) {
        send("PUT", "/me/player/repeat", "state" to mode)
    }

    suspend fun transfer(deviceId: String) {
        val body = buildJsonObject {
            putJsonArray("device_ids") { add(JsonPrimitive(deviceId)) }
            put("play", true)
        }
        send("PUT", "/me/player", body = body)
    }

    private suspend inline fun <reified T> get(path: String, vararg query: Pair<String, Any?>): T? {
        val body = send("GET", path, *query).ifBlank { return null }
        return try {
            SpotifyJson.decodeFromString<T>(body)
        } catch (e: SerializationException) {
            throw IOException("Spotify 응답을 읽지 못했습니다: $path", e)
        }
    }

    private suspend fun send(
        method: String,
        path: String,
        vararg query: Pair<String, Any?>,
        body: JsonObject? = null,
    ): String = withContext(Dispatchers.IO) {
        val waitMs = blockedUntil.get() - now()
        if (waitMs > 0) throw tooManyRequests(waitMs)

        val url = "$baseUrl$path".toHttpUrl().newBuilder()
            .apply { query.forEach { (key, value) -> if (value != null) addQueryParameter(key, value.toString()) } }
            .build()
        val payload = if (method == "GET") null else (body?.toString() ?: "").toRequestBody(JSON_TYPE)
        fun execute(token: String) = http.newCall(
            Request.Builder().url(url).method(method, payload)
                .header("Authorization", "Bearer $token")
                .header("Accept-Language", "ko")
                .build(),
        ).execute()

        val token = auth.accessToken()
        val first = execute(token)
        val response = if (first.code == HTTP_UNAUTHORIZED) {
            first.close()
            execute(auth.accessToken(rejected = token))
        } else {
            first
        }
        response.use {
            val text = it.body.string()
            if (it.isSuccessful) return@withContext text
            if (it.code == HTTP_TOO_MANY) {
                val pauseMs = (it.header("Retry-After")?.toLongOrNull() ?: DEFAULT_RETRY_SECONDS) * 1000
                blockedUntil.set(now() + pauseMs)
                throw tooManyRequests(pauseMs)
            }
            val error = runCatching { SpotifyJson.decodeFromString<ErrorResponse>(text).error }.getOrNull()
            throw SpotifyException(it.code, error?.reason, describe(it.code, error))
        }
    }

    private fun tooManyRequests(waitMs: Long): SpotifyException {
        val seconds = (waitMs + 999) / 1000
        val wait = if (seconds >= 120) "${seconds / 60}분" else "${seconds}초"
        return SpotifyException(HTTP_TOO_MANY, "RATE_LIMITED", "Spotify 요청 한도를 초과했습니다. $wait 후에 다시 시도해 주세요.")
    }

    private fun describe(status: Int, error: ErrorBody?): String = when {
        error?.reason == "PREMIUM_REQUIRED" -> "Spotify Premium이 필요한 기능입니다."
        error?.reason == NO_ACTIVE_DEVICE -> "재생할 기기가 없습니다. Spotify 앱을 실행해 주세요."
        status == HTTP_FORBIDDEN -> "Spotify에서 요청을 거부했습니다. ${error?.message.orEmpty()}".trim()
        status == HTTP_NOT_FOUND -> "Spotify에서 찾을 수 없습니다."
        else -> "Spotify 오류 ($status) ${error?.message.orEmpty()}".trim()
    }

    companion object {
        const val PAGE_SIZE = 50
        const val SEARCH_PAGE_SIZE = 10
        private const val TOP_TRACKS = 20
        const val NO_ACTIVE_DEVICE = "NO_ACTIVE_DEVICE"
        const val HTTP_NOT_FOUND = 404
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_TOO_MANY = 429
        private const val DEFAULT_RETRY_SECONDS = 5L
        private const val MAX_LIBRARY_URIS = 40
        private const val MAX_PLAY_URIS = 100
        private val JSON_TYPE = "application/json".toMediaType()
    }
}
