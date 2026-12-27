package app.otolune.spotify

import kotlin.math.abs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Page<T>(val items: List<T?> = emptyList(), val next: String? = null, val total: Int = 0)

@Serializable
data class Image(val url: String, val width: Int? = null)

@Serializable
data class Artist(val name: String = "", val id: String? = null, val uri: String? = null, val images: List<Image>? = null)

@Serializable
data class Album(
    val name: String = "",
    val images: List<Image>? = null,
    val id: String? = null,
    val uri: String? = null,
    val artists: List<Artist> = emptyList(),
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("album_type") val type: String? = null,
) {
    val year: String? get() = releaseDate?.take(YEAR_LENGTH)?.takeIf { it.length == YEAR_LENGTH }
    val cover: String? get() = images?.firstOrNull()?.url
}

private const val YEAR_LENGTH = 4

@Serializable
data class Track(
    val uri: String,
    val name: String,
    @SerialName("duration_ms") val durationMs: Long = 0,
    val artists: List<Artist> = emptyList(),
    val album: Album? = null,
    @SerialName("is_local") val isLocal: Boolean = false,
) {
    val artistNames: String get() = artists.joinToString(", ") { it.name }

    /** 목록용 작은 표지. Spotify 는 큰 것부터 준다. */
    val thumbnail: String? get() = album?.images?.lastOrNull { (it.width ?: 0) >= MIN_THUMBNAIL }?.url ?: cover
    val cover: String? get() = album?.images?.firstOrNull()?.url

    /** 싱글과 앨범에 따로 실린 같은 곡도 알아본다. 길이가 다르면 다른 버전으로 본다. */
    fun isSameSong(other: Track): Boolean = uri == other.uri ||
        (songKey == other.songKey && abs(durationMs - other.durationMs) <= SAME_SONG_MS)

    val songKey: String get() = "$name\n$artistNames".lowercase()
}

private const val SAME_SONG_MS = 3_000L

// Track 의 private companion 에 두면 직렬화 코드가 다른 클래스에서 접근하지 못해 앱이 죽는다.
private const val MIN_THUMBNAIL = 160

/** 좋아요 목록과 최근 들은 목록의 한 줄. */
@Serializable
data class SavedTrack(val track: Track? = null)

/** 2026년 2월 API 부터 track 이 item 으로 바뀌었다. 옛 응답도 읽는다. */
@Serializable
data class PlaylistEntry(val item: Track? = null, val track: Track? = null) {
    val content: Track? get() = item ?: track
}

@Serializable
data class PlaylistOwner(@SerialName("display_name") val displayName: String? = null, val id: String? = null)

@Serializable
data class Profile(val id: String = "")

@Serializable
data class PlaylistSize(val total: Int = 0)

@Serializable
data class Playlist(
    val id: String,
    val uri: String,
    val name: String = "",
    val images: List<Image>? = null,
    val owner: PlaylistOwner? = null,
    val items: PlaylistSize? = null,
    val tracks: PlaylistSize? = null,
    @SerialName("collaborative") val isCollaborative: Boolean = false,
    /** 곡이 바뀔 때마다 달라진다. */
    @SerialName("snapshot_id") val snapshotId: String? = null,
) {
    val cover: String? get() = images?.firstOrNull()?.url
    val trackCount: Int? get() = (items ?: tracks)?.total
}

@Serializable
data class SearchResult(val tracks: Page<Track> = Page())

@Serializable
data class Device(
    val id: String? = null,
    val name: String = "",
    val type: String = "",
    @SerialName("is_active") val isActive: Boolean = false,
    @SerialName("is_restricted") val isRestricted: Boolean = false,
    @SerialName("volume_percent") val volumePercent: Int? = null,
    @SerialName("supports_volume") val supportsVolume: Boolean = false,
)

@Serializable
data class DeviceList(val devices: List<Device> = emptyList())

@Serializable
data class PlaybackResponse(
    val device: Device? = null,
    @SerialName("shuffle_state") val shuffle: Boolean = false,
    @SerialName("repeat_state") val repeat: String = "off",
    @SerialName("progress_ms") val progressMs: Long? = null,
    @SerialName("is_playing") val isPlaying: Boolean = false,
    val item: Track? = null,
    val context: PlayContext? = null,
)

/** 지금 어디(플레이리스트·앨범 등)에서 재생 중인지. */
@Serializable
data class PlayContext(val type: String = "", val uri: String = "")

@Serializable
data class QueueResponse(val queue: List<Track> = emptyList())

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresInSeconds: Long,
    @SerialName("refresh_token") val refreshToken: String? = null,
    val scope: String? = null,
)

@Serializable
data class ErrorBody(val status: Int = 0, val message: String = "", val reason: String? = null)

@Serializable
data class ErrorResponse(val error: ErrorBody = ErrorBody())

/** 플레이리스트의 판. 다른 곳에서 고친 뒤에도 내가 본 순서를 기준으로 바꾸게 해 준다. */
@Serializable
data class PlaylistSnapshot(@SerialName("snapshot_id") val id: String? = null)

/**
 * 화면에 보이는 이름으로 가수를 찾는다. 쉼표가 든 이름(Tyler, The Creator)은 잘려 있을 수 있어 일부만 맞아도 되고,
 * 그래도 없으면 첫 가수다.
 */
fun List<Artist>.named(name: String): Artist? = filter { it.id != null }.let { known ->
    known.firstOrNull { it.name == name } ?: known.firstOrNull { name in it.name.split(", ") } ?: known.firstOrNull()
}
