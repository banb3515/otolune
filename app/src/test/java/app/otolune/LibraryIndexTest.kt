package app.otolune

import app.otolune.library.LibraryIndex
import app.otolune.library.TrackSource
import app.otolune.library.searchKey
import app.otolune.reading.JapaneseReader
import app.otolune.reading.PronunciationStore
import app.otolune.reading.ReadingBackup
import app.otolune.reading.ReadingScript
import app.otolune.spotify.Artist
import app.otolune.spotify.Page
import app.otolune.spotify.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LibraryIndexTest {
    private val store = PronunciationStore(JapaneseReader(), MemorySettings(), MemorySettings()) { ReadingScript.HANGUL }
    private val index = LibraryIndex(store, pageGapMs = 0)

    private fun track(id: String, name: String, artist: String = "가수") =
        Track(uri = "spotify:track:$id", name = name, artists = listOf(Artist(artist)))

    private val heaven = track("1", "天国", "Mrs. GREEN APPLE")
    private val night = track("2", "夜に駆ける", "YOASOBI")
    private val tokyo = track("3", "Hello", "東京事変")

    private fun source(vararg tracks: Track) = TrackSource("liked") { offset ->
        Page(listOfNotNull(tracks.getOrNull(offset)), if (offset + 1 < tracks.size) "next" else null, tracks.size)
    }

    private suspend fun find(query: String) = index.find(query, 10).map { it.name }

    @Test
    fun `한글이나 로마자 발음으로 곡을 찾는다`() = runBlocking {
        index.load(listOf(source(heaven, night, tokyo)))
        assertEquals(3, index.size.value)
        listOf("텐고쿠", "텐고", "tengoku", "TENGOKU", "天国").forEach { assertEquals(it, listOf("天国"), find(it)) }
        listOf("요루니카케루", "요루니 까케루", "yoru ni kakeru").forEach { assertEquals(it, listOf("夜に駆ける"), find(it)) }
        assertEquals(listOf("Hello"), find("도쿄지헨"))
        assertEquals(emptyList<String>(), find("없는 노래"))
        assertEquals(emptyList<String>(), find(" "))
    }

    @Test
    fun `고친 발음으로도 찾는다`() = runBlocking {
        index.load(listOf(source(heaven)))
        store.edit("天国", "헤븐")
        assertEquals(listOf("天国"), find("헤븐"))
    }

    @Test
    fun `실패한 곳은 다음에 다시 읽고 끝난 곳은 다시 읽지 않는다`() = runBlocking {
        var calls = 0
        val flaky = TrackSource("a") {
            calls++
            if (calls == 1) throw java.io.IOException("끊김")
            Page(listOf(heaven), null, 1)
        }
        index.load(listOf(flaky))
        assertEquals(0, index.size.value)
        repeat(2) { index.load(listOf(flaky)) }
        assertEquals(1, index.size.value)
        assertEquals(2, calls)
    }

    @Test
    fun `받아쓰기가 조금 틀려도 말한 곡을 찾는다`() = runBlocking {
        val remix = track("4", "Melt - Remix", "ryo")
        index.load(listOf(source(heaven, night, tokyo, remix)))
        suspend fun hear(vararg heard: String) = index.hear(heard.toList(), 10).map { it.track.name to it.isSure }
        val sure = listOf("夜に駆ける" to true)
        listOf("요루니 카케루", "요루 니가 케루", "夜にかける", "yoasobi 夜に駆ける", "yoru ni kakeru").forEach { assertEquals(it, sure, hear(it)) }
        assertEquals("후보 가운데 맞는 것을 쓴다", sure, hear("여름이 가게", "요루니 카케루"))
        assertEquals(listOf("Melt - Remix" to true), hear("melt"))
        assertEquals("가수만 말하면 틀지 않고 보여 준다", listOf("夜に駆ける" to false), hear("yoasobi"))
        assertEquals(emptyList<Any>(), hear("안녕하세요 반갑습니다"))
        assertEquals(emptyList<Any>(), hear(""))
    }

    @Test
    fun `어느 곡인지 헷갈리면 바로 틀지 않는다`() = runBlocking {
        val idol = track("5", "アイドル", "YOASOBI")
        val love = track("6", "アイ", "YOASOBI")
        val cover = track("7", "天国", "다른 가수")
        val album = track("8", "夜に駆ける", "YOASOBI")
        index.load(listOf(source(love, idol, heaven, cover, night, album)))
        suspend fun sure(heard: String) = index.hear(listOf(heard), 10).filter { it.isSure }.map { it.track.uri }
        assertEquals("짧은 제목이 겹쳐도 긴 제목을 고른다", listOf(idol.uri), sure("YOASOBI アイドル"))
        assertEquals("제목이 같은 다른 가수의 곡", emptyList<String>(), sure("텐고쿠"))
        assertEquals("앨범에 또 실린 같은 곡", listOf(night.uri), sure("요루니 카케루"))
    }

    @Test
    fun `곡이 담긴 곳을 알고 앱에서 바꾼 것을 따라간다`() = runBlocking {
        var calls = 0
        fun list(version: String, vararg tracks: Track) = TrackSource("list", version) {
            calls++
            Page(tracks.toList(), null, tracks.size)
        }
        index.load(listOf(list("1", heaven)))
        assertEquals(true, index.contains("list", heaven.copy(uri = "spotify:track:album")))
        assertEquals(false, index.contains("list", night))
        index.added("list", listOf(night))
        index.removed("list", listOf(heaven.uri))
        assertEquals(listOf(false, true), listOf(heaven, night).map { index.contains("list", it) })
        index.load(listOf(list("1", heaven)))
        assertEquals(1, calls)
        index.load(listOf(list("2", tokyo)))
        assertEquals(listOf(false, true), listOf(night, tokyo).map { index.contains("list", it) })
    }

    @Test
    fun `장음과 띄어쓰기 차이는 무시한다`() {
        assertEquals(searchKey("Tokyo"), searchKey("Tōkyō"))
        assertEquals(searchKey("tokyo"), searchKey("Tou kyou"))
    }

    @Test
    fun `고친 발음을 파일로 옮기면 그대로 돌아온다`() = runBlocking {
        store.edit("天国", "헤븐")
        val other = PronunciationStore(JapaneseReader(), MemorySettings(), MemorySettings()) { ReadingScript.HANGUL }
        other.restore(ReadingBackup.decode(ReadingBackup.encode(store.edits())))
        assertEquals("헤븐", other.reading("天国"))
    }

    @Test
    fun `다른 파일이면 불러오지 않는다`() {
        listOf("", "아무 글", "{}", """{"readings":{"a":"b"}}""", """{"app":"other","readings":{}}""").forEach {
            assertThrows(it, UserException::class.java) { ReadingBackup.decode(it) }
        }
    }
}
