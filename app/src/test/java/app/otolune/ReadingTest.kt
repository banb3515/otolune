package app.otolune

import app.otolune.reading.JapaneseReader
import app.otolune.reading.KanaToHangul
import app.otolune.reading.PronunciationStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingTest {
    private fun check(vararg cases: Pair<String, String?>) {
        val wrong = cases.mapNotNull { (source, expected) ->
            val actual = reader.read(source)
            if (actual == expected) null else "$source → $actual (기대 $expected)"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test
    fun `표시를 끄면 발음이 사라지고 다시 켜면 돌아온다`() = runBlocking {
        val options = MemorySettings()
        val store = PronunciationStore(reader, MemorySettings(), options)
        assertEquals("아이도루", store.reading("アイドル"))
        store.setEnabled(false)
        assertNull(store.reading("アイドル"))
        assertNull(store.cached("アイドル"))
        assertEquals("아이도루", store.known("アイドル"))
        assertEquals(false, PronunciationStore(reader, MemorySettings(), options).isEnabled.value)
        store.setEnabled(true)
        assertEquals("아이도루", store.reading("アイドル"))
    }

    @Test
    fun `가나를 규칙대로 한글로 옮긴다`() {
        val cases = mapOf(
            "アイドル" to "아이도루",
            "きゃりーぱみゅぱみゅ" to "캬리파뮤파뮤",
            "がっこう" to "갓코우",
            "しんかんせん" to "신칸센",
            "ファンタジー" to "판타지",
            "ヴァイオリン" to "바이오린",
            "ん" to "응",
        )
        cases.forEach { (kana, hangul) -> assertEquals(kana, hangul, KanaToHangul.convert(kana)) }
    }

    @Test
    fun `한자가 섞인 제목을 읽는다`() = check(
        "夜に駆ける" to "요루니 카케루",
        "残酷な天使のテーゼ" to "잔코쿠나 텐시노 테제",
        "愛をこめて花束を" to "아이오 코메테 하나타바오",
        "君の名は" to "키미노 나와",
        "群青" to "군조",
        "怪獣の花唄" to "카이주노 하나우타",
        "ケセラセラ" to "케세라세라",
    )

    @Test
    fun `예외 사전이 자동 변환보다 먼저다`() = check(
        "春泥棒" to "하루도로보",
        "春泥棒 - Spring Thief" to "하루도로보",
        "正義 (feat. A)" to "세이기",
    )

    @Test
    fun `영어 부제와 참여 가수 표기는 뺀다`() = check(
        "アイドル (feat. YOASOBI)" to "아이도루",
        "アイドル - English Ver." to "아이도루",
        "藍(あお)" to "아오",
        "ｱｲﾄﾞﾙ" to "아이도루",
    )

    @Test
    fun `일본어가 없거나 한글이 섞이면 표시하지 않는다`() = check(
        "KICK BACK" to null,
        "좋은 날" to null,
        "봄날 (春日)" to null,
    )

    @Test
    fun `읽는 법을 모르는 한자가 있으면 표시하지 않는다`() = check("说谎" to null)

    private companion object {
        val reader = JapaneseReader()
    }
}
