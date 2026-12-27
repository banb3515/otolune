package app.otolune

import android.media.session.PlaybackState
import androidx.compose.runtime.MonotonicFrameClock
import app.otolune.playback.isPlaying
import app.otolune.ui.PlayerSheet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerSheetTest {
    /** 16ms 마다 한 장씩 그리는 시계. */
    private class Frames(private val scope: TestScope) : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(16)
            return onFrame(scope.testScheduler.currentTime * 1_000_000)
        }
    }

    private fun TestScope.openSheet() =
        PlayerSheet(CoroutineScope(coroutineContext + Frames(this)), isOpen = true).apply { height = 1000 }

    @Test
    fun `조금 내리다 놓으면 끝까지 다시 올라간다`() = runTest {
        val sheet = openSheet()
        repeat(10) { sheet.drag(15f) }
        assertEquals(0.15f, sheet.hidden, 0.001f)
        assertTrue(sheet.staysOpen(velocity = 0f))
        sheet.settle(isOpen = true)
        advanceUntilIdle()
        assertEquals(0f, sheet.hidden, 0f)
    }

    @Test
    fun `오분의 일쯤 내리다 멈추고 놓으면 끝까지 닫힌다`() = runTest {
        val sheet = openSheet()
        sheet.drag(200f)
        assertFalse(sheet.staysOpen(velocity = 0f))
        sheet.settle(isOpen = false)
        advanceUntilIdle()
        assertEquals(1f, sheet.hidden, 0f)
    }

    @Test
    fun `빠르게 튕기면 거리보다 방향을 따른다`() = runTest {
        val sheet = openSheet()
        sheet.drag(50f)
        assertFalse(sheet.staysOpen(velocity = 1500f))
        sheet.drag(400f)
        assertTrue(sheet.staysOpen(velocity = -1500f))
    }

    @Test
    fun `움직이는 도중에 다시 잡으면 손을 따라온다`() = runTest {
        val sheet = openSheet()
        sheet.settle(isOpen = false)
        testScheduler.advanceTimeBy(100)
        sheet.drag(-10_000f)
        advanceUntilIdle()
        assertEquals(0f, sheet.hidden, 0f)
    }

    @Test
    fun `곡을 불러오는 동안은 재생 중으로 본다`() {
        assertTrue(isPlaying(PlaybackState.STATE_PLAYING))
        assertTrue(isPlaying(PlaybackState.STATE_BUFFERING))
        assertFalse(isPlaying(PlaybackState.STATE_PAUSED))
        assertFalse(isPlaying(null))
    }
}
