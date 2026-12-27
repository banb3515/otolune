package app.otolune.reading

/**
 * 가나를 한글로 옮긴다.
 *
 * 청음은 위치와 관계없이 거센소리(か=카, た=타)로 적어 탁음(が=가, だ=다)과 구분하고,
 * 장음(ー)은 적지 않으며, ん 은 ㄴ 받침, っ 은 ㅅ 받침으로 적는다.
 */
object KanaToHangul {
    private const val HANGUL_FIRST = 0xAC00
    private const val HANGUL_LAST = 0xD7A3
    private const val FINALS_PER_SYLLABLE = 28
    private const val FINAL_NIEUN = 4
    private const val FINAL_SIOT = 19
    private const val HIRAGANA_TO_KATAKANA = 0x60

    private fun row(kana: String, hangul: String): List<Pair<String, String>> =
        kana.split(" ").zip(hangul.split(" "))

    private val single: Map<String, String> = listOf(
        row("ア イ ウ エ オ", "아 이 우 에 오"),
        row("カ キ ク ケ コ", "카 키 쿠 케 코"),
        row("サ シ ス セ ソ", "사 시 스 세 소"),
        row("タ チ ツ テ ト", "타 치 츠 테 토"),
        row("ナ ニ ヌ ネ ノ", "나 니 누 네 노"),
        row("ハ ヒ フ ヘ ホ", "하 히 후 헤 호"),
        row("マ ミ ム メ モ", "마 미 무 메 모"),
        row("ヤ ユ ヨ ワ ヰ ヱ ヲ", "야 유 요 와 이 에 오"),
        row("ラ リ ル レ ロ", "라 리 루 레 로"),
        row("ガ ギ グ ゲ ゴ", "가 기 구 게 고"),
        row("ザ ジ ズ ゼ ゾ", "자 지 즈 제 조"),
        row("ダ ヂ ヅ デ ド", "다 지 즈 데 도"),
        row("バ ビ ブ ベ ボ", "바 비 부 베 보"),
        row("パ ピ プ ペ ポ", "파 피 푸 페 포"),
        row("ァ ィ ゥ ェ ォ ャ ュ ョ ヮ ヴ ヵ ヶ", "아 이 우 에 오 야 유 요 와 부 카 케"),
    ).flatten().toMap()

    private val digraph: Map<String, String> = listOf(
        row("キャ キュ キョ ギャ ギュ ギョ", "캬 큐 쿄 갸 규 교"),
        row("シャ シュ ショ シェ ジャ ジュ ジョ ジェ", "샤 슈 쇼 셰 자 주 조 제"),
        row("チャ チュ チョ チェ ヂャ ヂュ ヂョ", "차 추 초 체 자 주 조"),
        row("ニャ ニュ ニョ ヒャ ヒュ ヒョ", "냐 뉴 뇨 햐 휴 효"),
        row("ビャ ビュ ビョ ピャ ピュ ピョ", "뱌 뷰 뵤 퍄 퓨 표"),
        row("ミャ ミュ ミョ リャ リュ リョ", "먀 뮤 묘 랴 류 료"),
        row("ファ フィ フェ フォ フュ", "파 피 페 포 퓨"),
        row("ティ ディ トゥ ドゥ テュ デュ", "티 디 투 두 튜 듀"),
        row("ウィ ウェ ウォ イェ", "위 웨 워 예"),
        row("ヴァ ヴィ ヴェ ヴォ ヴュ", "바 비 베 보 뷰"),
        row("ツァ ツィ ツェ ツォ", "차 치 체 초"),
        row("クァ クィ クェ クォ グァ", "콰 퀴 퀘 쿼 과"),
        row("キェ ニェ ヒェ スィ ズィ", "켸 녜 혜 시 지"),
    ).flatten().toMap()

    fun isKana(char: Char): Boolean =
        char in 'ぁ'..'ゖ' || char in 'ァ'..'ヺ' || char == 'ー'

    fun toKatakana(text: String): String =
        text.map { if (it in 'ぁ'..'ゖ') it + HIRAGANA_TO_KATAKANA else it }.joinToString("")

    /** 가나가 아닌 글자는 그대로 둔다. */
    fun convert(kana: String): String {
        val source = toKatakana(kana)
        val out = StringBuilder()
        var index = 0
        while (index < source.length) {
            val pair = if (index + 1 < source.length) digraph[source.substring(index, index + 2)] else null
            if (pair != null) {
                out.append(pair)
                index += 2
                continue
            }
            when (val char = source[index]) {
                'ー' -> Unit
                'ン' -> if (!out.closeLastSyllable(FINAL_NIEUN)) out.append('응')
                'ッ' -> out.closeLastSyllable(FINAL_SIOT)
                else -> out.append(single[char.toString()] ?: char)
            }
            index++
        }
        return out.toString()
    }

    /** 마지막 글자가 받침 없는 한글이면 받침을 붙이고 true 를 돌려준다. */
    private fun StringBuilder.closeLastSyllable(final: Int): Boolean {
        val last = lastOrNull()?.code ?: return false
        val isOpen = last in HANGUL_FIRST..HANGUL_LAST && (last - HANGUL_FIRST) % FINALS_PER_SYLLABLE == 0
        if (isOpen) setCharAt(length - 1, (last + final).toChar())
        return isOpen
    }
}
