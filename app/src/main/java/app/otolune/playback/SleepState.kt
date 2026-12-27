package app.otolune.playback

/** 켜 둔 재생 타이머. */
data class SleepState(
    /** 멈출 시각(epoch ms). 곡이 끝날 때 멈추는데 지금 일시 정지 중이면 모른다. */
    val stopsAt: Long?,
    /** 곡이 끝날 때 멈추는 타이머면 그 곡의 제목. 휴대폰 세션과 Web API 가 똑같이 주는 것이 제목뿐이다. */
    val trackTitle: String? = null,
) {
    val endsWithTrack: Boolean get() = trackTitle != null

    /**
     * 재생 상태가 바뀌었을 때의 타이머. 정한 곡이 끝나 이미 다음 곡으로 넘어갔으면 null 이고, 바로 멈춰야 한다.
     * 사용자가 곡을 넘겼으면 새 곡이 끝날 때 멈춘다.
     */
    fun follow(track: NowPlaying?, elapsedNow: Long, clockNow: Long): SleepState? {
        if (!endsWithTrack || track == null) return this
        val hasEnded = track.title != trackTitle && stopsAt != null && clockNow >= stopsAt - NATURAL_END_MS
        if (hasEnded) return null
        val next = ofTrack(track, elapsedNow, clockNow)
        // 위치를 잴 때마다 조금씩 달라지는 것은 무시한다.
        val isSame = next.trackTitle == trackTitle && next.stopsAt != null && stopsAt != null &&
            kotlin.math.abs(next.stopsAt - stopsAt) < JITTER_MS
        return if (isSame) this else next
    }

    companion object {
        /** 다음 곡의 첫 소리가 나지 않게 끝나기 조금 전에 멈춘다. */
        const val TRACK_END_LEAD_MS = 1_200L
        private const val NATURAL_END_MS = 3_000L
        private const val JITTER_MS = 700L

        fun ofTrack(track: NowPlaying, elapsedNow: Long, clockNow: Long): SleepState {
            val left = track.durationMs - track.positionAt(elapsedNow) - TRACK_END_LEAD_MS
            val isKnown = track.isPlaying && track.durationMs > 0
            return SleepState(if (isKnown) clockNow + left.coerceAtLeast(0) else null, track.title)
        }
    }
}
