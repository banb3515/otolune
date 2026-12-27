package app.otolune

import app.otolune.karaoke.KaraokeBook
import app.otolune.karaoke.KaraokeBrand
import app.otolune.karaoke.KaraokeMatcher
import app.otolune.karaoke.KaraokeSong
import app.otolune.karaoke.KaraokeSource
import app.otolune.reading.JapaneseReader
import app.otolune.reading.PronunciationStore
import app.otolune.reading.ReadingScript
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class KaraokeTest {
    private val api = MockWebServer()
    private val tj = MockWebServer()
    private val settings = MemorySettings()
    private var time = 10_000_000_000L
    private val pronunciation = PronunciationStore(JapaneseReader(), MemorySettings(), MemorySettings()) { ReadingScript.HANGUL }
    private val matcher = KaraokeMatcher(pronunciation::allReadings)

    @Before fun start() { api.start(); tj.start() }
    @After fun stop() { api.close(); tj.close() }

    private fun book() = KaraokeBook(KaraokeSource(OkHttpClient(), api.url("/karaoke/"), tj.url("/search")), matcher, settings) { time }

    private fun song(number: String, title: String, singer: String) = KaraokeSong(number, title, singer)
    private fun number(title: String, artist: String, vararg found: KaraokeSong) =
        runBlocking { matcher.match(title, artist, found.toList()).song?.number }

    private fun tjRow(number: String, title: String, singer: String) = """<p class="count"><span class="mo-title">곡번호</span>
        <span class="num2">$number</span></p></li><li class="grid-item title3"><ul><li><p class="ico exclusive">60이상 반주기 전용곡</p></li></ul>
        <p class=""><span>$title</span></p></li><li class="grid-item title4 singer"><p><span>$singer</span></p></li>"""

    @Test
    fun `꾸밈말이 달라도 제목과 가수가 같으면 찾는다`() {
        assertEquals("1", number("前前前世 (movie ver.)", "RADWIMPS", song("1", "前前前世(Movie ver.)(映画'君の名は。' OST)", "RADWIMPS")))
        assertEquals("2", number("アイドル", "YOASOBI", song("2", "アイドル (\"[推しの子]\"OP)", "YOASOBI")))
        assertEquals("3", number("Gold ～また逢う日まで～", "宇多田ヒカル", song("3", "Gold 〜また逢う日まで〜(映画 OST)", "宇多田ヒカル")))
        assertEquals("4", number("Lemon - Remastered", "米津玄師", song("9", "Blue Lemonade", "米津玄師"), song("4", "Lemon", "米津玄師")))
    }

    @Test
    fun `가수를 다르게 적어도 알아본다`() {
        assertEquals("1", number("밤양갱", "BIBI", song("1", "밤양갱", "비비(BIBI)")))
        assertEquals("2", number("打上花火", "DAOKO, 米津玄師", song("2", "打上花火", "DAOKO X 米津玄師")))
        assertEquals("3", number("マリーゴールド", "Aimyon", song("3", "マリーゴールド", "あいみょん")))
        assertEquals("4", number("残酷な天使のテーゼ", "Yoko Takahashi", song("4", "残酷な天使のテーゼ", "高橋洋子")))
        assertEquals("5", number("シャルル", "バルーン", song("5", "シャルル", "バルーン(Feat.Flower)")))
    }

    @Test
    fun `다른 가수의 같은 제목은 정하지 않고 후보로 둔다`() = runBlocking {
        val match = matcher.match("ライラック", "Mrs. GREEN APPLE", listOf(song("1", "ライラック", "美波"), song("2", "ライラックの夢", "Mrs. GREEN APPLE")))
        assertNull(match.song)
        assertEquals(listOf("1"), match.candidates.map { it.number })
    }

    @Test
    fun `버전이 다르면 정하지 않는다`() {
        assertNull(number("Love (Part 2)", "A", song("1", "Love(Part 1)", "A")))
        assertEquals("2", number("Love (Part 2)", "A", song("1", "Love(Part 1)", "A"), song("2", "Love(Part 2)", "A")))
        assertNull(number("アイドル", "YOASOBI", song("1", "アイドル(English Ver.)", "YOASOBI")))
        assertNull(number("Song - Remix", "A", song("1", "Song", "A")))
        assertNull(number("Song", "A", song("1", "Song(봄)", "A"), song("2", "Song(겨울)", "A")))
        assertEquals("1", number("Song - Live", "A", song("1", "Song", "A")))
    }

    @Test
    fun `가수 이름 조각이 우연히 같으면 정하지 않는다`() {
        assertNull(number("Song", "AC/DC", song("1", "Song", "DC")))
        assertNull(number("Song", "(G)I-DLE", song("1", "Song", "G")))
        assertEquals("1", number("Song", "(G)I-DLE", song("1", "Song", "(여자)아이들((G)I-DLE)")))
    }

    @Test
    fun `TJ 화면을 읽지 못하면 없다고 저장하지 않는다`() = runBlocking {
        val book = book()
        book.setBrands(setOf(KaraokeBrand.TJ))
        api.enqueue(MockResponse(body = "[]"))
        tj.enqueue(MockResponse(body = "<html>바뀐 화면"))
        assertTrue(book.find("Lemon", "A").isEmpty())
        api.enqueue(MockResponse(body = """[{"no":"1","title":"Lemon","singer":"B"}]"""))
        tj.enqueue(MockResponse(code = 500))
        assertEquals(1, book.find("Lemon", "A")[KaraokeBrand.TJ]?.candidates?.size)
        assertFalse(book.isFresh("Lemon", "A"))
    }

    @Test
    fun `기호는 빼고 가장 긴 부분으로 찾는다`() {
        assertEquals("Gold", KaraokeMatcher.queryFor("Gold ～また～"))
        assertEquals("AC", KaraokeMatcher.queryFor("AC/DC"))
        assertEquals("天国", KaraokeMatcher.queryFor("天国 (Live)"))
        assertNull(KaraokeMatcher.queryFor("!!!"))
        assertNull(KaraokeMatcher.queryFor(""))
    }

    @Test
    fun `TJ 화면에서 번호와 제목과 가수를 읽는다`() {
        val rows = "<html>" + tjRow("28153", "Unravel(東京喰種 OP)\u200B", "\u200BTK From 凛として時雨") + tjRow("1", "A &amp; B", "C")
        assertEquals(
            listOf(song("28153", "Unravel(東京喰種 OP)", "TK From 凛として時雨"), song("1", "A & B", "C")),
            KaraokeSource.parseTj(rows),
        )
        assertEquals(emptyList<KaraokeSong>(), KaraokeSource.parseTj("<html>검색 결과를 찾을 수 없습니다."))
    }

    @Test
    fun `켜지 않으면 아무 데도 묻지 않는다`() = runBlocking {
        assertTrue(book().find("天国", "Mrs. GREEN APPLE").isEmpty())
        assertEquals(0, api.requestCount + tj.requestCount)
    }

    @Test
    fun `찾은 번호는 저장해 다시 묻지 않는다`() = runBlocking {
        book().setBrands(setOf(KaraokeBrand.TJ))
        api.enqueue(MockResponse(body = """[{"brand":"tj","no":"52924","title":"天国","singer":"Mrs. GREEN APPLE","composer":null}]"""))
        assertEquals("52924", book().find("天国", "Mrs. GREEN APPLE")[KaraokeBrand.TJ]?.song?.number)
        time += 365L * 24 * 60 * 60 * 1000
        assertEquals("52924", book().find("天国", "Mrs. GREEN APPLE")[KaraokeBrand.TJ]?.song?.number)
        assertEquals(1, api.requestCount)
        assertEquals(0, tj.requestCount)
        assertEquals("/karaoke/song/%E5%A4%A9%E5%9B%BD/tj.json", api.takeRequest().url.encodedPath)
    }

    @Test
    fun `API 에 빠진 TJ 곡은 홈페이지에서 찾고 없는 곡은 일주일 뒤 다시 찾는다`() = runBlocking {
        val book = book()
        book.setBrands(setOf(KaraokeBrand.TJ))
        api.enqueue(MockResponse(body = "[]"))
        tj.enqueue(MockResponse(body = "<html>검색 결과를 찾을 수 없습니다."))
        assertNull(book.find("シャルル", "バルーン")[KaraokeBrand.TJ]?.song)
        assertTrue(book.isFresh("シャルル", "バルーン"))
        time += 8L * 24 * 60 * 60 * 1000
        assertFalse(book.isFresh("シャルル", "バルーン"))
        api.enqueue(MockResponse(code = 500))
        tj.enqueue(MockResponse(body = tjRow("28700", "シャルル", "バルーン(Feat.Flower)")))
        assertEquals("28700", book.find("シャルル", "バルーン")[KaraokeBrand.TJ]?.song?.number)
    }

    @Test
    fun `한 회사가 실패해도 다른 회사는 보여 주고 실패는 저장하지 않는다`() = runBlocking {
        val book = book()
        book.setBrands(setOf(KaraokeBrand.KY))
        api.enqueue(MockResponse(code = 500))
        assertTrue(book.find("天国", "Mrs. GREEN APPLE").isEmpty())
        api.enqueue(MockResponse(body = "<html>"))
        assertTrue(book.find("天国", "Mrs. GREEN APPLE").isEmpty())
        assertFalse(book.isFresh("天国", "Mrs. GREEN APPLE"))
    }

    @Test
    fun `고른 후보는 그대로 남는다`() = runBlocking {
        val book = book()
        book.setBrands(setOf(KaraokeBrand.KY))
        api.enqueue(MockResponse(body = """[{"no":"44438","title":"Pretender","singer":"Official髭男dism"}]"""))
        val match = book.find("Pretender", "HIGEDAN")[KaraokeBrand.KY]!!
        assertNull(match.song)
        book.pick(KaraokeBrand.KY, "Pretender", "HIGEDAN", match.candidates.single())
        assertEquals("44438", book().saved("Pretender", "HIGEDAN")[KaraokeBrand.KY]?.song?.number)
        assertEquals(setOf(KaraokeBrand.KY), book().brands.value)
    }
}
