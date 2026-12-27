package app.otolune.karaoke

import java.text.Normalizer

/** 이름 하나를 읽는 법들. 일본어가 아니면 비어 있다. */
typealias Readings = suspend (String) -> List<String>

/** Spotify 와 노래방 회사가 다르게 적은 제목과 가수를 맞춰 본다. */
class KaraokeMatcher(private val readings: Readings) {
    /**
     * 제목이 같은 곡만 후보로 남기고, 가수까지 같으면 그 곡으로 정한다.
     * 다른 가수의 곡이거나 「Part 2」, 「English ver.」처럼 버전이 다르면 정하지 않는다.
     */
    suspend fun match(title: String, artist: String, found: List<KaraokeSong>): KaraokeMatch {
        val wanted = titleKey(title)
        // 꾸밈말이 짧은 쪽이 원곡에 가깝다.
        val sameTitle = found.filter { wanted.isNotEmpty() && titleKey(it.title) == wanted }.distinctBy { it.number }.sortedBy { it.title.length }
        val names = artistKeys(artist)
        val sameArtist = sameTitle.filter { song -> artistKeys(song.singer).any { it in names } }
        return KaraokeMatch(certain(title, sameArtist), (sameArtist + (sameTitle - sameArtist.toSet())).take(MAX_CANDIDATES))
    }

    private fun certain(title: String, songs: List<KaraokeSong>): KaraokeSong? {
        val sameVersion = songs.filter { versions(it.title) == versions(title) }
        return sameVersion.firstOrNull { letters(it.title) == letters(title) }
            ?: sameVersion.firstOrNull { letters(it.title) == titleKey(title) }
            ?: sameVersion.singleOrNull()
    }

    private suspend fun artistKeys(artist: String): Set<String> {
        // 「(G)I-DLE」의 G 같은 조각은 다른 가수와 우연히 같을 수 있다.
        val parts = artist.split(ARTIST_BREAK).filterNot { part -> letters(part).let { it.length == 1 && it[0] in 'a'..'z' } }
        val names = (listOf(artist) + parts).filter { it.isNotBlank() }
        return names.flatMap { name -> listOf(letters(name)) + (listOf(name) + readings(name)).flatMap(::romajiKeys) }
            .filterTo(mutableSetOf()) { it.isNotEmpty() }
    }

    companion object {
        private const val MAX_CANDIDATES = 10
        private val OPENING = charArrayOf('(', '[', '{', '【')
        private val ARTIST_BREAK = Regex("""[(\[（【)\]）】,，&]|\s[xX×/]\s|\b(?:feat|ft|with)\b\.?""", RegexOption.IGNORE_CASE)
        private val MARKS = Regex("\\p{Mn}+")
        private val LONG_VOWELS = listOf("ou" to "o", "oo" to "o", "uu" to "u")

        /** 부르는 노래가 달라지는 표시. 라이브나 리마스터는 같은 노래라 넣지 않는다. */
        private val VERSION = Regex(
            """(?:part|pt|vol)\.?\s*\d+|remix|acoustic|english|japanese|korean|chinese|movie|\binst|\btv\b|short|ballad|리믹스|어쿠스틱|영어|일본어|한국어|日本語|英語|韓国語""",
            RegexOption.IGNORE_CASE,
        )
        private const val QUERY_SYMBOLS = " -.,&+"

        /** 괄호나 「 - 」 뒤의 「movie ver.」, 「애니 OP」 같은 꾸밈말을 뗀다. */
        private fun base(title: String): String {
            val text = Normalizer.normalize(title, Normalizer.Form.NFKC)
            val bracket = text.indexOfAny(OPENING, startIndex = 1.coerceAtMost(text.length))
            return (if (bracket > 0) text.take(bracket) else text).substringBefore(" - ").trim()
        }

        private fun letters(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase().filter { it.isLetterOrDigit() }

        private fun versions(title: String): Set<String> =
            VERSION.findAll(Normalizer.normalize(title, Normalizer.Form.NFKC).trim().removePrefix(base(title))).mapTo(mutableSetOf()) { letters(it.value) }

        fun titleKey(title: String): String = letters(base(title)).ifEmpty { letters(title) }

        /** 로마자 이름은 성과 이름의 순서나 장음을 다르게 적곤 한다. */
        private fun romajiKeys(name: String): List<String> {
            val plain = Normalizer.normalize(name, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
            if (plain.any { it.isLetter() && it !in 'a'..'z' }) return listOf(letters(name))
            val words = plain.split(' ').map { word -> word.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
            return listOf(words, words.reversed()).map { order ->
                LONG_VOWELS.fold(order.joinToString("")) { text, (long, short) -> text.replace(long, short) }
            }
        }

        /** 회사마다 물결표나 따옴표를 다르게 적어서, 기호로 끊은 것 중 가장 긴 부분으로 찾는다. 찾을 글자가 없으면 null 이다. */
        fun queryFor(title: String): String? = buildString {
            base(title).forEach { append(if (it.isLetterOrDigit() || it in QUERY_SYMBOLS) it else '\n') }
        }.split('\n').map { it.trim() }.filter { part -> part.any { it.isLetterOrDigit() } }.maxByOrNull { it.length }
    }
}
