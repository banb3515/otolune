package app.otolune

import app.otolune.ui.minutesText
import app.otolune.ui.shortDuration
import org.junit.Assert.assertEquals
import org.junit.Test

class TimerTest {
    @Test
    fun `남은 시간은 분으로 올려 보여 주고 1분 아래는 초로 보여 준다`() {
        assertEquals("5분", shortDuration(300_000))
        assertEquals("5분", shortDuration(241_000))
        assertEquals("1분", shortDuration(60_000))
        assertEquals("59초", shortDuration(58_500))
        assertEquals("2시간", minutesText(120))
        assertEquals("1시간 30분", minutesText(90))
    }
}
