package app.otolune

import app.otolune.playback.LastTrack
import app.otolune.playback.NowPlaying
import app.otolune.playback.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LastTrackTest {
    private val settings = MemorySettings()
    private val playing = NowPlaying(
        Source.PHONE, "天国", "Mrs. GREEN APPLE", uri = "spotify:track:a", durationMs = 200_000, positionMs = 10_000,
        measuredAt = 1_000, isPlaying = true, artUrl = "https://example.com/a.jpg",
    )

    @Test
    fun `재생 상태가 사라지면 마지막 곡을 그 자리에 멈춘다`() {
        val last = LastTrack(settings)
        last.follow(playing, 1_000)
        last.follow(null, 6_000)

        val shown = last.track.value!!
        assertEquals("天国", shown.title)
        assertFalse(shown.isPlaying)
        assertEquals(15_000L, shown.positionAt(60_000))
    }

    @Test
    fun `앱을 다시 켜도 멈춘 모습으로 남는다`() {
        LastTrack(settings).run {
            follow(playing, 1_000)
            follow(null, 6_000)
        }

        val reopened = LastTrack(settings)
        // 켠 직후에는 재생 상태를 아직 모른다.
        reopened.follow(null, 100)
        val shown = reopened.track.value!!
        assertEquals(playing.uri, shown.uri)
        assertEquals(playing.artUrl, shown.artUrl)
        assertFalse(shown.isPlaying)
        assertEquals(15_000L, shown.positionAt(60_000))
    }

    @Test
    fun `로그아웃하면 다시 켜도 남지 않는다`() {
        LastTrack(settings).run {
            follow(playing, 1_000)
            clear()
        }
        assertNull(LastTrack(settings).track.value)
    }

    @Test
    fun `저장된 값이 깨졌으면 비운다`() {
        settings.put(mapOf("track" to "{"))
        assertNull(LastTrack(settings).track.value)
    }
}
