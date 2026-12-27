package app.otolune

import app.otolune.spotify.Artist
import app.otolune.spotify.Track
import app.otolune.ui.DuplicateGroup
import app.otolune.ui.Slot
import app.otolune.ui.cleanupPlan
import app.otolune.ui.duplicatesOf
import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicatesTest {
    private fun track(uri: String, name: String = uri, ms: Long = 200_000, isLocal: Boolean = false) =
        Track(uri, name, ms, listOf(Artist("가수")), isLocal = isLocal)

    private fun slots(vararg tracks: Track?) = tracks.mapIndexed { index, track -> Slot(index.toString(), track) }

    /** Spotify 처럼 주소가 같은 곡을 모두 빼고, 정한 자리에 넣어 본다. */
    private fun clean(slots: List<Slot>, groups: List<DuplicateGroup> = duplicatesOf(slots)): List<String?> {
        val plan = cleanupPlan(slots, groups)
        val list = slots.map { it.track?.uri }.filterNot { it in plan.removed }.toMutableList()
        plan.restored.forEach { song ->
            list.removeAll { it == song.uri }
            list.add(song.position, song.uri)
        }
        return list
    }

    @Test
    fun `먼저 담긴 곡을 제자리에 남기고 나머지를 뺀다`() {
        val a = track("a")
        val b = track("b")
        assertEquals(listOf("a", "b", null, "c"), clean(slots(a, b, a, null, b, track("c"), a)))
        assertEquals(listOf("c", "b", "a"), clean(slots(track("c"), b, b, a, b, a)))
    }

    @Test
    fun `싱글과 앨범에 따로 실린 같은 곡도 찾는다`() {
        val single = track("single", "노래")
        val album = track("album", "노래", ms = 201_000)
        assertEquals(listOf("single", "x"), clean(slots(single, track("x"), album)))
        assertEquals(listOf("single", "x"), clean(slots(single, album, track("x"), single, album)))
    }

    @Test
    fun `길이가 다른 버전과 기기에 있는 곡은 중복으로 보지 않는다`() {
        assertEquals(emptyList<DuplicateGroup>(), duplicatesOf(slots(track("a", "노래"), track("b", "노래", ms = 260_000))))
        val local = track("spotify:local:1", isLocal = true)
        assertEquals(emptyList<DuplicateGroup>(), duplicatesOf(slots(local, local, null, null)))
    }

    @Test
    fun `고르지 않은 중복은 그대로 둔다`() {
        val list = slots(track("a"), track("b"), track("a"), track("b"))
        assertEquals(listOf("a", "b", "b"), clean(list, duplicatesOf(list).take(1)))
        assertEquals(listOf("a", "b", "a"), clean(list, duplicatesOf(list).drop(1)))
    }
}
