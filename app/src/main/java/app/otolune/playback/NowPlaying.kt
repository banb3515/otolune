package app.otolune.playback

import android.graphics.Bitmap
import app.otolune.spotify.PlaybackResponse

enum class Source { PHONE, WEB }

data class NowPlaying(
    val source: Source,
    val title: String,
    val artist: String,
    val album: String = "",
    val uri: String? = null,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    /** positionMs 를 잰 시각. 부팅 후 흐른 시간(elapsedRealtime) 기준이다. */
    val measuredAt: Long = 0,
    val isPlaying: Boolean = false,
    /** 재생하려고 곡을 불러오는 중이다. 이때도 isPlaying 은 true 다. */
    val isLoading: Boolean = false,
    val artUrl: String? = null,
    val art: Bitmap? = null,
    val shuffle: Boolean? = null,
    val repeat: String? = null,
    val deviceName: String? = null,
    val deviceType: String? = null,
    val deviceId: String? = null,
    /** 음량을 바꿀 수 있는 기기일 때만 있다. */
    val deviceVolume: Int? = null,
) {
    fun positionAt(now: Long): Long {
        val elapsed = if (isPlaying && !isLoading) (now - measuredAt).coerceAtLeast(0) else 0
        val upper = if (durationMs > 0) durationMs else Long.MAX_VALUE
        return (positionMs + elapsed).coerceIn(0, upper)
    }

    fun pausedAt(now: Long) = copy(isPlaying = false, isLoading = false, positionMs = positionAt(now), measuredAt = now)

    fun isSameTrack(other: NowPlaying?): Boolean =
        other != null && if (uri != null && other.uri != null) uri == other.uri else title == other.title

    companion object {
        private const val WIDGET_POLL_MS = 20_000L
        private const val IDLE_WIDGET_POLL_MS = 60_000L
        private const val AFTER_TRACK_MS = 1_500L

        /** 위젯을 위해 다음에 물을 때까지의 시간. 곡이 곧 끝나면 끝난 직후에 묻는다. */
        fun widgetPollDelay(web: NowPlaying?, now: Long): Long {
            if (web?.isPlaying != true) return IDLE_WIDGET_POLL_MS
            val left = web.durationMs - web.positionAt(now)
            return if (left in 1..WIDGET_POLL_MS) left + AFTER_TRACK_MS else WIDGET_POLL_MS
        }

        /** Web 상태를 이 시간 안에 받았으면 지금 상태로 본다. */
        const val FRESH_MS = 45_000L

        fun fromWeb(response: PlaybackResponse?, now: Long): NowPlaying? {
            val track = response?.item ?: return null
            return NowPlaying(
                source = Source.WEB,
                title = track.name,
                artist = track.artistNames,
                album = track.album?.name.orEmpty(),
                uri = track.uri,
                durationMs = track.durationMs,
                positionMs = response.progressMs ?: 0,
                measuredAt = now,
                isPlaying = response.isPlaying,
                artUrl = track.cover,
                shuffle = response.shuffle,
                repeat = response.repeat,
                deviceName = response.device?.name,
                deviceType = response.device?.type,
                deviceId = response.device?.id,
                deviceVolume = response.device?.volumePercent?.takeIf { response.device.supportsVolume },
            )
        }

        /**
         * 휴대폰의 Spotify 가 꺼져도 서버는 한동안 휴대폰에서 재생 중이라고 답한다. 휴대폰이 조용하면 멈춘 것으로 고친다.
         * last 는 꺼지기 직전 휴대폰의 상태다. 서버가 알려 주는 위치는 계속 흐를 수 있어, 같은 곡이면 이것을 쓴다.
         */
        fun withoutGhost(web: NowPlaying?, phone: NowPlaying?, phoneName: String?, last: NowPlaying?): NowPlaying? {
            val isGhost = web != null && web.isPlaying && phoneName != null && web.deviceName == phoneName && phone?.isPlaying != true
            if (!isGhost) return web
            val stopped = web.copy(isPlaying = false)
            return if (last != null && last.isSameTrack(web)) stopped.copy(positionMs = last.positionMs) else stopped
        }

        /**
         * 휴대폰의 Spotify 세션과 Web API 상태 중 지금 보여 줄 것을 고른다.
         * 휴대폰에서 재생 중이면 그쪽이 즉시 바뀌므로 먼저다. 휴대폰이 멈춰 있는데 더 나중에 받은 Web 상태가
         * 재생 중이거나 다른 곡이면 PC 같은 다른 기기에서 듣는 것이라 Web 을 쓴다.
         */
        fun choose(phone: NowPlaying?, web: NowPlaying?, now: Long): NowPlaying? {
            if (phone == null) return web
            if (web == null) return phone
            val isSameTrack = phone.isSameTrack(web)
            val isWebNewer = now - web.measuredAt < FRESH_MS && web.measuredAt > phone.measuredAt
            if (!phone.isPlaying && isWebNewer && (web.isPlaying || !isSameTrack)) return web
            if (!isSameTrack) return phone
            return phone.copy(
                uri = phone.uri ?: web.uri,
                artUrl = web.artUrl,
                shuffle = web.shuffle,
                repeat = web.repeat,
                deviceName = web.deviceName,
                deviceType = web.deviceType,
            )
        }
    }
}
