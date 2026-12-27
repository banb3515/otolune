package app.otolune

import app.otolune.playback.NowPlaying
import app.otolune.playback.PlayPlace
import app.otolune.playback.ResumeBook
import app.otolune.playback.ResumePoint
import app.otolune.playback.ResumeTracker
import app.otolune.playback.Source
import org.junit.Assert.assertEquals
import org.junit.Test

class ResumeTest {
    private val settings = MemorySettings()
    private val book = ResumeBook(settings)
    private val tracker = ResumeTracker(book)

    private fun playing(uri: String, at: Long = 0, position: Long = 0, isPlaying: Boolean = true) =
        NowPlaying(Source.PHONE, "제목 $uri", "가수", uri = uri, durationMs = 200_000, positionMs = position, measuredAt = at, isPlaying = isPlaying)

    private fun spot(context: String) = book.points.value[context]?.let { it.trackUri to it.positionMs }

    @Test
    fun `다른 목록으로 넘어가면 듣던 자리가 남는다`() {
        tracker.onState(playing("a"), 0)
        tracker.onPlace(PlayPlace("a", "list1"), 2_000)
        // 곡이 바뀐 것보다 장소가 먼저 도착해도 앞 곡의 자리를 적는다.
        tracker.onPlace(PlayPlace("b", "list2"), 90_000)
        tracker.onState(playing("b", at = 90_000), 90_000)
        assertEquals("a" to 90_000L, spot("list1"))
        tracker.onState(playing("b", at = 95_000, position = 5_000, isPlaying = false), 95_000)
        assertEquals("b" to 5_000L, spot("list2"))
        assertEquals(book.points.value, ResumeBook(settings).points.value)
    }

    @Test
    fun `목록 안에서 다음 곡으로 가면 그 곡으로 바뀐다`() {
        tracker.onState(playing("a"), 0)
        tracker.onPlace(PlayPlace("a", "list"), 0)
        tracker.onState(playing("b", at = 199_000), 199_000)
        assertEquals("거의 끝까지 들은 곡은 처음부터", "a" to 0L, spot("list"))
        tracker.onPlace(PlayPlace("b", "list"), 202_000)
        assertEquals("b" to 3_000L, spot("list"))
    }

    @Test
    fun `목록 없이 듣거나 어디인지 모르면 적지 않는다`() {
        tracker.onState(playing("a"), 0)
        tracker.onState(playing("a", isPlaying = false), 10)
        tracker.onPlace(PlayPlace("a", null), 20)
        assertEquals(emptyMap<String, ResumePoint>(), book.points.value)
    }

    @Test
    fun `오래된 목록부터 잊는다`() {
        repeat(101) { book.save(ResumePoint("list$it", "a", "제목", 0)) }
        assertEquals(100, book.points.value.size)
        assertEquals(null, book.points.value["list0"])
        book.remove(ResumePoint("list5", "a", "제목", 0))
        assertEquals(null, ResumeBook(settings).points.value["list5"])
    }

    @Test
    fun `목록에 없는 곡을 지우면 그 앞에 듣던 자리로 돌아간다`() {
        listOf("a", "b", "queued").forEach { book.save(ResumePoint("list", it, it, 1_000)) }
        book.remove(ResumePoint("list", "queued", "queued", 1_000))
        assertEquals("b" to 1_000L, spot("list"))
        assertEquals("b", ResumeBook(settings).points.value["list"]?.trackUri)
    }

    @Test
    fun `같은 곡을 다른 목록에서 다시 틀어도 옛 목록에 적지 않는다`() {
        tracker.onState(playing("a"), 0)
        tracker.onPlace(PlayPlace("a", "list1"), 1_000)
        tracker.onState(playing("b", at = 5_000), 5_000)
        tracker.onState(playing("a", at = 9_000), 9_000)
        tracker.onState(playing("a", at = 60_000, position = 51_000, isPlaying = false), 60_000)
        assertEquals("a" to 5_000L, spot("list1"))
    }
}
