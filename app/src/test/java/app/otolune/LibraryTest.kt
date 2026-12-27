package app.otolune

import app.otolune.library.LibraryOptions
import app.otolune.library.LibrarySort
import app.otolune.library.LibraryView
import app.otolune.library.arrange
import app.otolune.library.moving
import app.otolune.spotify.Playlist
import app.otolune.spotify.PlaylistOwner
import app.otolune.spotify.PlaylistSize
import app.otolune.ui.Neighbor
import app.otolune.ui.PlayHistory
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryTest {
    private class MemorySettings : Settings {
        private val values = mutableMapOf<String, String?>()
        override fun get(key: String) = values[key]
        override fun put(values: Map<String, String?>) = this.values.putAll(values)
    }

    private fun playlist(id: String, name: String, owner: String, size: Int) =
        Playlist(id, "spotify:playlist:$id", name, owner = PlaylistOwner(owner), items = PlaylistSize(size))

    private val playlists = listOf(
        playlist("a", "운동", "나", 10),
        playlist("b", "출근길", "가", 30),
        playlist("c", "드라이브", "나", 20),
    )

    private fun ids(view: LibraryView) = view.arrange(playlists).map { it.id }

    @Test
    fun `정렬 방식마다 순서가 달라진다`() {
        assertEquals(listOf("a", "b", "c"), ids(LibraryView(sort = LibrarySort.SPOTIFY)))
        assertEquals(listOf("c", "a", "b"), ids(LibraryView(sort = LibrarySort.NAME)))
        assertEquals(listOf("b", "c", "a"), ids(LibraryView(sort = LibrarySort.OWNER)))
        assertEquals(listOf("b", "c", "a"), ids(LibraryView(sort = LibrarySort.SIZE)))
    }

    @Test
    fun `직접 정한 순서에 없는 새 플레이리스트는 맨 위에 온다`() {
        assertEquals(listOf("b", "c", "a"), ids(LibraryView(sort = LibrarySort.CUSTOM, order = listOf("c", "a"))))
    }

    @Test
    fun `앞뒤 어느 쪽으로 옮겨도 목표 자리에 놓인다`() {
        assertEquals(listOf("b", "c", "a"), listOf("a", "b", "c").moving("a", "c"))
        assertEquals(listOf("c", "a", "b"), listOf("a", "b", "c").moving("c", "a"))
        assertEquals(listOf("a", "b"), listOf("a", "b").moving("a", "없음"))
    }

    @Test
    fun `순서를 바꾸면 직접 정한 순서로 바뀌고 다시 켜도 남는다`() {
        val settings = MemorySettings()
        LibraryOptions(settings).run { setGrid(true); setOrder(listOf("c", "a")) }
        assertEquals(LibraryView(true, LibrarySort.CUSTOM, listOf("c", "a")), LibraryOptions(settings).view.value)
    }

    @Test
    fun `이전 곡으로 돌아가면 기록도 한 칸 되감긴다`() {
        val (a, b, c) = listOf("a", "b", "c").map { Neighbor(it, "", null) }
        val history = PlayHistory().moveTo(a).moveTo(b).moveTo(b).moveTo(c)
        assertEquals(listOf(a, b), history.past)
        assertEquals(PlayHistory(listOf(a), b), history.moveTo(b))
    }
}
