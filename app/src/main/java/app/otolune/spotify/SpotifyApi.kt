package app.otolune.spotify

import app.otolune.Message
import app.otolune.R
import app.otolune.UserException
import java.io.IOException
import java.util.Locale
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

class SpotifyException(val status: Int, val reason: String?, message: Message) : UserException(message)

class SpotifyApi(
    private val auth: SpotifyAuth,
    private val http: OkHttpClient,
    private val baseUrl: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val blockedUntil = AtomicLong(0)

    /** 요청 한도에 걸려 더 기다려야 하는 시간. */
    val blockedForMs: Long get() = (blockedUntil.get() - now()).coerceAtLeast(0)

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

    suspend fun profile(): Profile = get("/me") ?: Profile()

    suspend fun track(id: String): Track? = get("/tracks/$id")

    /** 곡마다 앨범 정보가 빠져 온다. */
    suspend fun albumTracks(albumId: String, offset: Int): Page<Track> =
        get("/albums/$albumId/tracks", "limit" to PAGE_SIZE, "offset" to offset) ?: Page()

    suspend fun artist(id: String): Artist? = get("/artists/$id")

    suspend fun artistAlbums(artistId: String, offset: Int, groups: String = "album,single"): Page<Album> = get(
        "/artists/$artistId/albums",
        "include_groups" to groups, "limit" to ARTIST_ALBUMS_PAGE_SIZE, "offset" to offset,
    ) ?: Page()

    suspend fun createPlaylist(name: String): Playlist {
        val body = buildJsonObject {
            put("name", name)
            put("public", false)
        }
        return decode(send("POST", "/me/playlists", body = body))
    }

    /** 플레이리스트 맨 끝에 넣는다. */
    suspend fun addToPlaylist(playlistId: String, uris: List<String>) = uris.chunked(MAX_PLAYLIST_URIS).forEach { chunk ->
        send(
            "POST",
            "/playlists/$playlistId/items",
            body = buildJsonObject { putJsonArray("uris") { chunk.forEach { add(it) } } },
        )
    }

    /** 자리를 지정할 수 없어, 같은 곡이 여러 번 들어 있으면 모두 빠진다. */
    suspend fun removeFromPlaylist(playlistId: String, uris: List<String>): PlaylistSnapshot =
        uris.distinct().chunked(MAX_PLAYLIST_URIS).fold(PlaylistSnapshot()) { _, chunk ->
            val body = buildJsonObject { putJsonArray("items") { chunk.forEach { add(buildJsonObject { put("uri", it) }) } } }
            decode(send("DELETE", "/playlists/$playlistId/items", body = body))
        }

    suspend fun insertIntoPlaylist(playlistId: String, uri: String, position: Int): PlaylistSnapshot {
        val body = buildJsonObject {
            putJsonArray("uris") { add(uri) }
            put("position", position)
        }
        return decode(send("POST", "/playlists/$playlistId/items", body = body))
    }

    suspend fun playlistSnapshot(playlistId: String): PlaylistSnapshot =
        get("/playlists/$playlistId", "fields" to "snapshot_id") ?: PlaylistSnapshot()

    /** from 자리의 곡을 옮겨 to 자리에 오게 한다. 자리는 snapshot 판에서 센 것이다. */
    suspend fun movePlaylistItem(playlistId: String, from: Int, to: Int, snapshot: PlaylistSnapshot = PlaylistSnapshot()): PlaylistSnapshot {
        val body = buildJsonObject {
            put("range_start", from)
            put("insert_before", if (to > from) to + 1 else to)
            if (snapshot.id != null) put("snapshot_id", snapshot.id)
        }
        return decode(send("PUT", "/playlists/$playlistId/items", body = body))
    }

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
    suspend fun playInContext(contextUri: String, trackUri: String, deviceId: String? = null, positionMs: Long = 0) = play(
        buildJsonObject {
            put("context_uri", contextUri)
            putJsonObject("offset") { put("uri", trackUri) }
            if (positionMs > 0) put("position_ms", positionMs)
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

    /** 지금 곡 바로 다음에 재생될 자리에 넣는다. */
    suspend fun addToQueue(uri: String, deviceId: String? = null) {
        send("POST", "/me/player/queue", "uri" to uri, "device_id" to deviceId)
    }

    suspend fun setVolume(percent: Int, deviceId: String? = null) {
        send("PUT", "/me/player/volume", "volume_percent" to percent.coerceIn(0, 100), "device_id" to deviceId)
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
        return decode(send("GET", path, *query).ifBlank { return null })
    }

    private inline fun <reified T> decode(body: String): T = try {
        SpotifyJson.decodeFromString<T>(body)
    } catch (e: SerializationException) {
        throw UserException(Message(R.string.error_response), e)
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
                .header("Accept-Language", Locale.getDefault().language)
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
                ?.let { body -> if (isDeviceMissing(it.code, body)) body.copy(reason = NO_ACTIVE_DEVICE) else body }
            throw SpotifyException(it.code, error?.reason, describe(it.code, error))
        }
    }

    /** 고른 기기가 그사이 꺼졌으면 이유 없이 "Device not found" 만 온다. 곡이나 목록이 없다는 404 와 가린다. */
    private fun isDeviceMissing(status: Int, error: ErrorBody): Boolean =
        status == HTTP_NOT_FOUND && error.message.orEmpty().contains("device", ignoreCase = true)

    private fun tooManyRequests(waitMs: Long): SpotifyException {
        val seconds = (waitMs + 999) / 1000
        val wait = if (seconds >= 120) Message(R.string.duration_minutes, seconds / 60) else Message(R.string.duration_seconds, seconds)
        return SpotifyException(HTTP_TOO_MANY, "RATE_LIMITED", Message(R.string.error_rate_limit, wait))
    }

    private fun describe(status: Int, error: ErrorBody?): Message = when {
        error?.reason == "PREMIUM_REQUIRED" -> Message(R.string.error_premium)
        error?.reason == NO_ACTIVE_DEVICE -> Message(R.string.error_no_device)
        status == HTTP_FORBIDDEN -> Message(R.string.error_forbidden, error?.message.orEmpty())
        status == HTTP_NOT_FOUND -> Message(R.string.error_not_found)
        else -> Message(R.string.error_spotify, status, error?.message.orEmpty())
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
        private const val MAX_PLAYLIST_URIS = 100
        private const val ARTIST_ALBUMS_PAGE_SIZE = 10
        private val JSON_TYPE = "application/json".toMediaType()
    }
}
