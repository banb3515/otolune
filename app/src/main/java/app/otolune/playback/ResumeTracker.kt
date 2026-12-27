package app.otolune.playback

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 곡이 어느 플레이리스트나 앨범에서 재생되는지. */
data class PlayPlace(val trackUri: String, val contextUri: String?)

/** 재생 상태를 따라가며 듣던 자리를 적는다. 곡이 바뀌거나 멈출 때만 적는다. */
class ResumeTracker(private val book: ResumeBook) {
    private var playing: NowPlaying? = null

    /** 곡과 장소는 따로, 순서 없이 도착한다. 장소가 먼저 올 수 있어 몇 곡을 기억한다. */
    private var places: List<PlayPlace> = emptyList()

    fun start(scope: CoroutineScope, playback: PlaybackRepository) {
        scope.launch { playback.state.collect { onState(it, SystemClock.elapsedRealtime()) } }
        scope.launch { playback.place.collect { if (it != null) onPlace(it, SystemClock.elapsedRealtime()) } }
    }

    fun onState(next: NowPlaying?, now: Long) {
        val before = playing
        playing = next
        if (before != null && before.uri != next?.uri) {
            record(before, now)
            // 같은 곡을 나중에 다른 목록에서 틀면 옛 목록에 적히지 않게 잊는다.
            places = places.filterNot { it.trackUri == before.uri }
        }
        if (next != null && !next.isPlaying) record(next, now)
    }

    fun onPlace(place: PlayPlace, now: Long) {
        places = (places.filterNot { it.trackUri == place.trackUri } + place).takeLast(MAX_PLACES)
        playing?.let { record(it, now) }
    }

    private fun record(track: NowPlaying, now: Long) {
        val context = places.firstOrNull { it.trackUri == track.uri }?.contextUri ?: return
        val position = track.positionAt(now)
        // 거의 끝까지 들었으면 끝부분만 다시 나오지 않게 처음부터 튼다.
        val isNearEnd = track.durationMs > 0 && track.durationMs - position < NEAR_END_MS
        book.save(ResumePoint(context, track.uri ?: return, track.title, if (isNearEnd) 0 else position))
    }

    private companion object {
        const val MAX_PLACES = 4
        const val NEAR_END_MS = 10_000L
    }
}
