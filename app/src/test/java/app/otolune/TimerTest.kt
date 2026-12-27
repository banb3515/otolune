package app.otolune

import app.otolune.ui.minutesText
import app.otolune.ui.shortDuration
import org.junit.Assert.assertEquals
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
}
