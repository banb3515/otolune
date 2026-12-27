package app.otolune

import app.otolune.reading.JapaneseReader
import app.otolune.reading.KanaToHangul
import app.otolune.reading.KanaToRomaji
import app.otolune.reading.PronunciationStore
import app.otolune.reading.ReadingScript
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingTest {
    private fun check(vararg cases: Pair<String, String?>, script: ReadingScript = ReadingScript.HANGUL) {
        val wrong = cases.mapNotNull { (source, expected) ->
            val actual = reader.read(source, script)
            if (actual == expected) null else "$source → $actual (기대 $expected)"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test
    fun `표시를 끄면 발음이 사라지고 다시 켜면 돌아온다`() = runBlocking {
        val options = MemorySettings()
        val store = PronunciationStore(reader, MemorySettings(), options) { ReadingScript.HANGUL }
        assertEquals("아이도루", store.reading("アイドル"))
        store.setEnabled(false)
        assertNull(store.reading("アイドル"))
        assertNull(store.cached("アイドル"))
        assertEquals("아이도루", store.known("アイドル"))
        assertEquals(false, PronunciationStore(reader, MemorySettings(), options) { ReadingScript.HANGUL }.isEnabled.value)
        store.setEnabled(true)
        assertEquals("아이도루", store.reading("アイドル"))
    }

    @Test
    fun `제목을 단어로 나눠 읽는다`() {
        fun words(title: String, script: ReadingScript = ReadingScript.HANGUL) =
            reader.words(title, script).map { listOf(it.text, it.kana, it.reading) }
        assertEquals(listOf(listOf("夜", "よる", "요루"), listOf("に", "に", "니"), listOf("駆ける", "かける", "카케루")), words("夜に駆ける"))
        assertEquals(listOf("yoru", "ni", "kakeru"), words("夜に駆ける (Into The Night)", ReadingScript.ROMAJI).map { it[2] })
        assertEquals(listOf(listOf("東京", "とうきょう", "토쿄")), words("東京 - Live"))
        assertEquals(emptyList<Any>(), words("Lemon"))
    }

    @Test
    fun `정해 둔 발음과 어긋나는 풀이는 보이지 않는다`() = runBlocking {
        val store = PronunciationStore(reader, MemorySettings(), MemorySettings()) { ReadingScript.HANGUL }
        suspend fun words(title: String) = store.words(title).map { it.text to it.reading }
        assertEquals(listOf("延々" to "엔엔"), words("延々"))
        assertEquals(3, words("夜に駆ける").size)
        store.edit("夜に駆ける", "요루니 카케루")
        assertEquals("띄어쓰기만 다르면 그대로 나눈다", 3, words("夜に駆ける").size)
        store.edit("夜に駆ける", "밤을 달리다")
        assertEquals(listOf("夜に駆ける" to "밤을 달리다"), words("夜に駆ける"))
    }

    @Test
    fun `자주 틀리는 가수 이름을 바로 읽는다`() {
        check("須田景凪" to "스다 케이나", "米津玄師" to "요네즈 켄시", "藤井風" to "후지이 카제", "菅田将暉" to "스다 마사키")
        check("須田景凪" to "Suda Keina", "米津玄師" to "Yonezu Kenshi", script = ReadingScript.ROMAJI)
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
    fun `가나를 헵번식 로마자로 옮긴다`() {
        val cases = mapOf(
            "アイドル" to "aidoru",
            "がっこう" to "gakkou",
            "マッチ" to "matchi",
            "しんかんせん" to "shinkansen",
            "れんあい" to "ren'ai",
            "ファンタジー" to "fantajī",
            "ヴァイオリン" to "vaiorin",
            "きゃりー" to "kyarī",
            "あっ" to "a",
        )
        cases.forEach { (kana, romaji) -> assertEquals(kana, romaji, KanaToRomaji.convert(kana)) }
    }

    @Test
    fun `로마자는 조사를 띄어 쓰고 낱말 첫 글자를 대문자로 쓴다`() = check(
        "夜に駆ける" to "Yoru ni Kakeru",
        "残酷な天使のテーゼ" to "Zankoku na Tenshi no Tēze",
        "愛をこめて花束を" to "Ai o Komete Hanataba o",
        "君の名は" to "Kimi no Na wa",
        "群青" to "Gunjō",
        "春泥棒 - Spring Thief" to "Harudorobō",
        "すきなの?Hello世界" to "Suki na no?Hello Sekai",
        "KICK BACK" to null,
        script = ReadingScript.ROMAJI,
    )

    @Test
    fun `예외 사전에는 한글과 로마자가 모두 있다`() {
        val lines = checkNotNull(javaClass.getResourceAsStream("/reading/overrides.tsv")).bufferedReader().readLines()
        assertEquals(emptyList<String>(), lines.filter { line -> line.split('\t').let { it.size != 3 || it.any(String::isBlank) } })
    }

    @Test
    fun `글자를 고르지 않으면 앱 언어를 따르고 고친 발음은 글자마다 따로 남는다`() = runBlocking {
        var language = ReadingScript.HANGUL
        val store = PronunciationStore(reader, MemorySettings(), MemorySettings()) { language }
        store.edit("アイドル", "아이돌")
        language = ReadingScript.ROMAJI
        store.refreshScript()
        assertEquals("Aidoru", store.reading("アイドル"))
        store.edit("アイドル", "Idol")
        assertEquals("Idol", store.reading("アイドル"))
        store.setScript(ReadingScript.HANGUL)
        assertEquals("아이돌", store.reading("アイドル"))
        store.refreshScript()
        assertEquals(ReadingScript.HANGUL, store.script.value)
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
