package app.otolune

import android.media.session.PlaybackState
import app.otolune.playback.NowPlaying
import app.otolune.playback.Source
import app.otolune.playback.isLoading
import app.otolune.playback.sessionState
import app.otolune.playback.settleMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionStateTest {
    private val track = NowPlaying(Source.PHONE, "天国", "Mrs. GREEN APPLE")

    @Test
    fun `불러오는 중은 재생이나 멈춤과 구분한다`() {
        assertTrue(isLoading(PlaybackState.STATE_BUFFERING))
        assertTrue(isLoading(PlaybackState.STATE_SKIPPING_TO_PREVIOUS))
        assertFalse(isLoading(PlaybackState.STATE_PLAYING))
        assertFalse(isLoading(PlaybackState.STATE_PAUSED))
        assertFalse(isLoading(null))
    }

    @Test
    fun `알림창에는 불러오는 중을 그대로 알린다`() {
        assertEquals(PlaybackState.STATE_BUFFERING, sessionState(track.copy(isPlaying = true, isLoading = true)))
        assertEquals(PlaybackState.STATE_PLAYING, sessionState(track.copy(isPlaying = true)))
        assertEquals(PlaybackState.STATE_PAUSED, sessionState(track))
    }

    @Test
    fun `재생을 시작할 때는 Spotify 카드가 다 만들어진 뒤에 알린다`() {
        val playing = track.copy(isPlaying = true)
        val loading = playing.copy(isLoading = true)
        val spotifyCardMs = 300L
        assertTrue(settleMs(track, playing, hasReloaded = false) > spotifyCardMs)
        assertTrue(settleMs(loading, playing, hasReloaded = true) > spotifyCardMs)
        assertTrue(settleMs(playing, playing, hasReloaded = true) > spotifyCardMs)
        assertTrue(settleMs(playing, playing.copy(title = "慶びの種"), hasReloaded = false) > spotifyCardMs)
    }

    @Test
    fun `위치나 좋아요만 바뀌면 오래 기다리지 않는다`() {
        val playing = track.copy(isPlaying = true)
        assertEquals(100L, settleMs(playing, playing.copy(positionMs = 5_000), hasReloaded = false))
        assertEquals(100L, settleMs(playing, null, hasReloaded = false))
    }

    @Test
    fun `불러오는 동안에는 재생 시간이 흐르지 않는다`() {
        val playing = track.copy(isPlaying = true, durationMs = 60_000, measuredAt = 1_000)
        assertEquals(2_000L, playing.positionAt(3_000))
        assertEquals(0L, playing.copy(isLoading = true).positionAt(3_000))
    }
}
