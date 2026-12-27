package app.otolune

import app.otolune.playback.NowPlaying
import app.otolune.playback.SleepState
import app.otolune.playback.Source
import app.otolune.playback.Volume
import app.otolune.playback.fadeOut
import app.otolune.ui.minutesText
import app.otolune.ui.shortDuration
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimerTest {
    @Test
    fun `남은 시간은 분으로 올려 보여 주고 1분 아래는 초로 보여 준다`() {
        assertEquals(Message(R.string.duration_minutes, 5), shortDuration(300_000))
        assertEquals(Message(R.string.duration_minutes, 5), shortDuration(241_000))
        assertEquals(Message(R.string.duration_minutes, 1), shortDuration(60_000))
        assertEquals(Message(R.string.duration_seconds, 59L), shortDuration(58_500))
        assertEquals(Message(R.string.duration_hours, 2), minutesText(120))
        assertEquals(Message(R.string.duration_hours_minutes, 1, 30), minutesText(90))
    }

    private val song = NowPlaying(Source.PHONE, "天国", "가수", durationMs = 200_000, positionMs = 50_000, measuredAt = 0, isPlaying = true)
    private val stopsAt = 150_000 - SleepState.TRACK_END_LEAD_MS

    @Test
    fun `곡이 끝나면 멈추는 타이머는 멈춤과 되감기를 따라간다`() {
        val armed = SleepState.ofTrack(song, elapsedNow = 0, clockNow = 0)
        assertEquals(SleepState(stopsAt, "天国"), armed)
        assertEquals(armed, armed.follow(song, 10_000, 10_000))
        assertEquals(null, armed.follow(song.copy(isPlaying = false), 10_000, 10_000)?.stopsAt)
        val rewound = armed.follow(song.copy(positionMs = 0, measuredAt = 10_000), 10_000, 10_000)
        assertEquals(stopsAt + 60_000, rewound?.stopsAt)
        assertEquals(armed, armed.follow(null, 10_000, 10_000))
    }

    @Test
    fun `곡을 넘기면 새 곡이 끝날 때 멈추고 저절로 넘어갔으면 바로 멈춘다`() {
        val armed = SleepState.ofTrack(song, elapsedNow = 0, clockNow = 0)
        val next = song.copy(title = "다음 곡", positionMs = 0, measuredAt = 10_000)
        assertEquals("다음 곡", armed.follow(next, 10_000, 10_000)?.trackTitle)
        assertNull(armed.follow(next.copy(measuredAt = 150_000), 150_000, 150_000))
    }

    private class FakeVolume(var level: Int) : Volume {
        val history = mutableListOf<Int>()
        override suspend fun get() = level
        override suspend fun set(level: Int) {
            this.level = level
            history += level
        }
    }

    @Test
    fun `정한 시간 동안 소리를 0까지 줄이고 되돌릴 음량을 알려 준다`() = runTest {
        val volume = FakeVolume(6)
        assertEquals(6, fadeOut(volume, 12_000) { true })
        assertEquals(listOf(5, 4, 3, 2, 1, 0), volume.history)
        assertEquals(12_000, testScheduler.currentTime)
    }

    @Test
    fun `줄이는 중에 타이머를 끄면 바로 끝내고 되돌릴 음량을 알려 준다`() = runTest {
        val volume = FakeVolume(6)
        assertEquals(6, fadeOut(volume, 12_000) { volume.level > 4 })
        assertEquals(6_000, testScheduler.currentTime)
    }

    @Test
    fun `줄이다 실패해도 되돌릴 음량을 잃지 않는다`() = runTest {
        val volume = object : Volume {
            var level = 6
            override suspend fun get() = level
            override suspend fun set(level: Int) = if (level == 3) throw IOException("끊김") else this.level = level
        }
        assertEquals(6, fadeOut(volume, 12_000) { true })
        assertEquals(0, volume.level)
    }

    @Test
    fun `줄이는 중에 음량을 직접 바꾸면 더 건드리지 않는다`() = runTest {
        val volume = FakeVolume(6)
        val fading = async { fadeOut(volume, 12_000) { true } }
        delay(4_500)
        volume.level = 9
        assertNull(fading.await())
        assertEquals(9, volume.level)
    }
}
