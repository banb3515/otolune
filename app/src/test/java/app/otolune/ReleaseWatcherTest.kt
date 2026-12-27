package app.otolune

import app.otolune.release.ReleaseWatcher
import app.otolune.spotify.Album
import app.otolune.spotify.Artist
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseWatcherTest {
    private val settings = MemorySettings()
    private var singles = listOf(Album("옛 싱글", id = "old", releaseDate = "2026-12-20"))
    private var isBroken = false

    private fun watcher() = ReleaseWatcher(settings, { LocalDate.of(2026, 12, 27) }) { _, group ->
        if (isBroken) throw IOException("끊김")
        if (group == "single") singles else emptyList()
    }

    private suspend fun ReleaseWatcher.names(): List<String> = buildList { check { add(it.album.name) } }

    @Test
    fun `켠 뒤에 나온 것만 한 번 알린다`() = runBlocking {
        watcher().watch(Artist("가수", "id"))
        assertEquals(emptyList<String>(), watcher().names())
        singles = listOf(
            Album("새 싱글", id = "new", releaseDate = "2026-12-27"),
            Album("새 싱글", id = "copy", releaseDate = "2026-12-27"),
            Album("뒤늦게 등록된 싱글", id = "late", releaseDate = "2010-01-01"),
            Album("연도만 있는 싱글", id = "year", releaseDate = "2026"),
        ) + singles
        assertEquals(listOf("새 싱글"), watcher().names())
        assertEquals(emptyList<String>(), watcher().names())
    }

    @Test
    fun `확인에 실패하면 다음에 알린다`() = runBlocking {
        watcher().watch(Artist("가수", "id"))
        singles = listOf(Album("새 싱글", id = "new", releaseDate = "2026-12-26"))
        isBroken = true
        assertEquals(emptyList<String>(), watcher().names())
        isBroken = false
        assertEquals(listOf("새 싱글"), watcher().names())
    }

    @Test
    fun `알리다가 멈추면 다음에 다시 알린다`() = runBlocking {
        watcher().watch(Artist("가수", "id"))
        singles = listOf(Album("새 싱글", id = "new", releaseDate = "2026-12-26"))
        assertThrows(IllegalStateException::class.java) { runBlocking { watcher().check { error("멈춤") } } }
        assertEquals(listOf("새 싱글"), watcher().names())
    }

    @Test
    fun `목록을 받지 못하면 켜지지 않고 끄면 사라진다`() {
        val watcher = watcher()
        isBroken = true
        assertThrows(IOException::class.java) { runBlocking { watcher.watch(Artist("가수", "id")) } }
        assertTrue(watcher.artists.value.isEmpty())
        isBroken = false
        runBlocking { watcher.watch(Artist("가수", "id")) }
        watcher.unwatch("id")
        assertTrue(watcher().artists.value.isEmpty())
    }
}
