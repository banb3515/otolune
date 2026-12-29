package app.otolune.playback

import android.util.Log
import app.otolune.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 재생이 끝나거나 Spotify 가 꺼져도 화면에 남겨 둘 마지막 곡. 앱을 다시 켜도 멈춘 모습으로 보인다. */
class LastTrack(private val settings: Settings) {
    @Serializable
    private data class Saved(
        val title: String,
        val artist: String,
        val album: String,
        val uri: String?,
        val durationMs: Long,
        val positionMs: Long,
        val artUrl: String?,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val _track = MutableStateFlow(stored())
    val track: StateFlow<NowPlaying?> = _track.asStateFlow()

    /** 재생 상태가 바뀔 때마다 부른다. 상태가 사라지면 마지막 곡을 그 자리에 멈춘다. */
    fun follow(state: NowPlaying?, now: Long) {
        val next = state ?: _track.value?.pausedAt(now)
        _track.value = next
        val saved = next?.run { Saved(title, artist, album, uri, durationMs, positionAt(now), artUrl) }
        settings.put(mapOf(TRACK to saved?.let { json.encodeToString(it) }))
    }

    fun clear() {
        _track.value = null
        settings.put(mapOf(TRACK to null))
    }

    private fun stored(): NowPlaying? = try {
        settings[TRACK]?.let { json.decodeFromString<Saved>(it) }?.run {
            NowPlaying(Source.PHONE, title, artist, album, uri, durationMs, positionMs, artUrl = artUrl)
        }
    } catch (e: SerializationException) {
        Log.w("LastTrack", "마지막 곡을 읽지 못했습니다.", e)
        null
    }

    private companion object {
        const val TRACK = "track"
    }
}
