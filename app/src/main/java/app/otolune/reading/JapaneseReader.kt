package app.otolune.reading

import com.atilika.kuromoji.ipadic.Token
import com.atilika.kuromoji.ipadic.Tokenizer
import java.text.Normalizer

/** 발음을 적는 글자. */
enum class ReadingScript { HANGUL, ROMAJI }

/**
 * 일본어 제목을 한글이나 로마자 발음으로 옮긴다.
 *
 * 한글 규칙은 Windows 용 Spicetify 확장(ko-pron)의 convert.js 를 옮긴 것이라, 바꾸면 두 기기의 표시가 달라진다.
 */
class JapaneseReader {
    // 사전을 읽는 데 1초 안팎이 걸려 처음 쓸 때 한 번만 만든다.
    private val tokenizer by lazy { Tokenizer() }

    /** 제목이나 가수 이름 → (한글, 로마자) */
    private val overrides: Map<String, Map<ReadingScript, String>> by lazy {
        val artists = rows("/reading/artists.tsv", ARTIST_COLUMNS).associate { (name, kana) -> name to readingsOf(kana) }
        artists + rows("/reading/overrides.tsv", OVERRIDE_COLUMNS).associate { (title, hangul, romaji) ->
            title to mapOf(ReadingScript.HANGUL to hangul, ReadingScript.ROMAJI to romaji)
        }
    }

    private fun rows(path: String, columns: Int): List<List<String>> =
        checkNotNull(JapaneseReader::class.java.getResourceAsStream(path)).bufferedReader().useLines { lines ->
            lines.map { it.split('\t') }.filter { it.size == columns }.toList()
        }

    private fun readingsOf(kana: String): Map<ReadingScript, String> {
        val words = kana.split(' ')
        return mapOf(
            ReadingScript.HANGUL to words.joinToString(" ", transform = KanaToHangul::convert),
            ReadingScript.ROMAJI to words.joinToString(" ") { word -> KanaToRomaji.convert(word).replaceFirstChar { it.uppercase() } },
        )
    }

    /** 일본어가 없거나, 읽는 법을 모르는 한자가 섞여 있으면 null. */
    fun read(title: String, script: ReadingScript): String? {
        val source = japanesePart(title).ifEmpty { return null }
        return overrides[source]?.get(script) ?: convert(source, script)
    }

    private fun convert(source: String, script: ReadingScript): String? {
        val isRomaji = script == ReadingScript.ROMAJI
        val out = StringBuilder()
        val word = StringBuilder()
        var isLowercase = false
        fun flush() {
            val kana = word.toString()
            out.append(
                when {
                    !isRomaji -> KanaToHangul.convert(kana)
                    isLowercase && out.isNotBlank() -> KanaToRomaji.convert(kana)
                    else -> KanaToRomaji.convert(kana).replaceFirstChar { it.uppercase() }
                },
            )
            word.clear()
        }

        var previous: Token? = null
        for (token in tokenizer.tokenize(source)) {
            val surface = token.surface
            if (!KANA.containsMatchIn(surface) && !KANJI.containsMatchIn(surface)) {
                flush()
                if (isRomaji && previous != null && surface.first().isLetterOrDigit()) out.append(' ')
                if (surface != "ー") surface.forEach { out.append(PUNCTUATION[it] ?: it) }
                previous = null
                continue
            }
            val kana = listOf(token.pronunciation, token.reading).firstOrNull { !it.isNullOrEmpty() && it != "*" }
                ?: surface
            if (KANJI.containsMatchIn(kana)) return null
            if (previous != null && !(if (isRomaji) attachesInRomaji(token, previous) else attaches(token, previous))) {
                flush()
                out.append(' ')
            }
            if (isRomaji && previous == null && out.lastOrNull()?.isLetterOrDigit() == true) out.append(' ')
            if (word.isEmpty()) isLowercase = standsAlone(token)
            // 단어를 통째로 바꿔야 요음·받침이 토큰 경계를 넘어 이어진다.
            word.append(kana)
            previous = token
        }
        flush()
        return out.toString()
            .replace("・", "·")
            .replace(Regex("""\s+([,.!?~)’])"""), "$1")
            .replace(SPACES, " ")
            .replace(Regex("""[,.\s]+$"""), "")
            .trim()
            .ifEmpty { null }
    }

    private fun attaches(token: Token, previous: Token): Boolean {
        val surface = token.surface
        val before = previous.surface
        val isDigitRun = token.partOfSpeechLevel2 == "数" && previous.partOfSpeechLevel2 == "数"
        // 사전에 없는 가나 단어가 잘게 쪼개진 경우: 이어진 가타카나, 한 글자짜리 가나 조각
        val isSplitKatakana = KATAKANA_ONLY.matches(surface) && KATAKANA_ONLY.matches(before)
        val isSplitKana = KANA_ONLY.matches(surface) && KANA_ONLY.matches(before) &&
            (surface.length == 1 || (before.length == 1 && previous.partOfSpeechLevel1 !in ATTACHED_POS))
        return token.partOfSpeechLevel1 in ATTACHED_POS ||
            token.partOfSpeechLevel2 == "接尾" ||
            (token.partOfSpeechLevel2 == "非自立" && token.partOfSpeechLevel1 != "名詞") ||
            previous.partOfSpeechLevel1 == "接頭詞" ||
            isDigitRun || surface.first() in CONTINUING_KANA || isSplitKatakana || isSplitKana
    }

    /** 로마자에서는 조사와 だ·な 를 앞말과 띄어 쓴다(yoru ni kakeru). 한글은 붙여 쓴다(요루니 카케루). */
    private fun attachesInRomaji(token: Token, previous: Token): Boolean = when {
        token.surface.first() in CONTINUING_KANA -> true
        standsAlone(token) -> false
        standsAlone(previous) -> token.partOfSpeechLevel1 == "助動詞"
        else -> attaches(token, previous)
    }

    private fun standsAlone(token: Token): Boolean =
        (token.partOfSpeechLevel1 == "助詞" && token.surface !in VERB_ENDINGS) || token.conjugationType in COPULAS

    companion object {
        private const val OVERRIDE_COLUMNS = 3
        private const val ARTIST_COLUMNS = 2

        /** 조사로 분류되지만 동사에 붙는 말. */
        private val VERB_ENDINGS = setOf("て", "ば", "ちゃ", "じゃ", "ながら", "つつ", "たり", "だり")
        private val COPULAS = setOf("特殊・ダ", "特殊・デス")
        private val KANJI = Regex("[\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff々〆]")
        private val KANA = Regex("[\u3041-\u3096\u30a1-\u30fa]")
        private val HANGUL = Regex("[가-힣]")
        private val KATAKANA_ONLY = Regex("[\u30a1-\u30faー]+")
        private val KANA_ONLY = Regex("[\u3041-\u3096\u30a1-\u30faー]+")
        private val SPACES = Regex("""\s+""")
        private val WHOLE_TITLE_WITH_READING = Regex("^[\u3400-\u9fff々]+\\(([\u3041-\u3096ー]+)\\)$")
        private val BRACKETED = Regex("""[(\[【][^)\]】]*[)\]】]""")
        private val CREDIT = Regex("""feat|ft\.|with|prod|ver|solo|mix""", RegexOption.IGNORE_CASE)
        private val TRAILING_CREDIT = Regex("""\s*(?:-\s*)?\b(?:feat|ft)\.?\s.*$""", RegexOption.IGNORE_CASE)
        private val ENGLISH_SUBTITLE = Regex("""\s-[\x20-\x7e]+-$""")
        private val DASH = Regex("""\s*[-–—]\s+""")
        private val VERSION_NOTE = Regex("""\bver\b|\bfrom\b|mix\b""", RegexOption.IGNORE_CASE)
        private val ATTACHED_POS = setOf("助詞", "助動詞")
        private const val CONTINUING_KANA = "ぁぃぅぇぉっゃゅょゎんァィゥェォッャュョヮンー"
        private val PUNCTUATION = mapOf(
            '、' to ", ", '。' to ". ", '・' to "·", '「' to "‘", '」' to "’", '『' to "‘", '』' to "’", '〜' to "~",
        )

        fun hasJapanese(text: String): Boolean =
            (KANA.containsMatchIn(text) || KANJI.containsMatchIn(text)) && !HANGUL.containsMatchIn(text)

        /** 영어 부제(- English, (feat. …) 등)를 떼고 일본어 부분만 남긴다. 예외 사전의 키이기도 하다. */
        fun japanesePart(title: String): String {
            val cleaned = Normalizer.normalize(title, Normalizer.Form.NFKC)
                .replace(SPACES, " ").trim()
                // 藍(あお)처럼 제목 전체에 괄호로 읽는 법을 적어 둔 경우 그 읽기를 쓴다.
                .replace(WHOLE_TITLE_WITH_READING, "$1")
                .replace(BRACKETED) { match ->
                    if (hasJapanese(match.value) && !CREDIT.containsMatchIn(match.value)) match.value else " "
                }
                .replace(TRAILING_CREDIT, "")
                .replace(ENGLISH_SUBTITLE, "")
            return cleaned.split(DASH)
                .filterIndexed { index, part ->
                    hasJapanese(part) && !(index > 0 && VERSION_NOTE.containsMatchIn(part))
                }
                .joinToString(" - ").replace(SPACES, " ").trim()
        }
    }
}
