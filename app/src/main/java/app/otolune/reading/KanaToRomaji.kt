package app.otolune.reading

/**
 * 가나를 헵번식 로마자로 옮긴다.
 *
 * 장음(ー)은 앞 모음에 줄을 긋고(ō), っ 은 다음 자음을 겹치며, 모음과 y 앞의 ん 은 n' 로 적는다.
 */
object KanaToRomaji {
    private fun row(kana: String, romaji: String): List<Pair<String, String>> =
        kana.split(" ").zip(romaji.split(" "))

    private val single: Map<String, String> = listOf(
        row("ア イ ウ エ オ", "a i u e o"),
        row("カ キ ク ケ コ", "ka ki ku ke ko"),
        row("サ シ ス セ ソ", "sa shi su se so"),
        row("タ チ ツ テ ト", "ta chi tsu te to"),
        row("ナ ニ ヌ ネ ノ", "na ni nu ne no"),
        row("ハ ヒ フ ヘ ホ", "ha hi fu he ho"),
        row("マ ミ ム メ モ", "ma mi mu me mo"),
        row("ヤ ユ ヨ ワ ヰ ヱ ヲ", "ya yu yo wa i e o"),
        row("ラ リ ル レ ロ", "ra ri ru re ro"),
        row("ガ ギ グ ゲ ゴ", "ga gi gu ge go"),
        row("ザ ジ ズ ゼ ゾ", "za ji zu ze zo"),
        row("ダ ヂ ヅ デ ド", "da ji zu de do"),
        row("バ ビ ブ ベ ボ", "ba bi bu be bo"),
        row("パ ピ プ ペ ポ", "pa pi pu pe po"),
        row("ァ ィ ゥ ェ ォ ャ ュ ョ ヮ ヴ ヵ ヶ", "a i u e o ya yu yo wa vu ka ke"),
    ).flatten().toMap()

    private val digraph: Map<String, String> = listOf(
        row("キャ キュ キョ ギャ ギュ ギョ", "kya kyu kyo gya gyu gyo"),
        row("シャ シュ ショ シェ ジャ ジュ ジョ ジェ", "sha shu sho she ja ju jo je"),
        row("チャ チュ チョ チェ ヂャ ヂュ ヂョ", "cha chu cho che ja ju jo"),
        row("ニャ ニュ ニョ ヒャ ヒュ ヒョ", "nya nyu nyo hya hyu hyo"),
        row("ビャ ビュ ビョ ピャ ピュ ピョ", "bya byu byo pya pyu pyo"),
        row("ミャ ミュ ミョ リャ リュ リョ", "mya myu myo rya ryu ryo"),
        row("ファ フィ フェ フォ フュ", "fa fi fe fo fyu"),
        row("ティ ディ トゥ ドゥ テュ デュ", "ti di tu du tyu dyu"),
        row("ウィ ウェ ウォ イェ", "wi we wo ye"),
        row("ヴァ ヴィ ヴェ ヴォ ヴュ", "va vi ve vo vyu"),
        row("ツァ ツィ ツェ ツォ", "tsa tsi tse tso"),
        row("クァ クィ クェ クォ グァ", "kwa kwi kwe kwo gwa"),
        row("キェ ニェ ヒェ スィ ズィ", "kye nye hye si zi"),
    ).flatten().toMap()

    private val LONG = mapOf('a' to 'ā', 'i' to 'ī', 'u' to 'ū', 'e' to 'ē', 'o' to 'ō')
    private const val NEEDS_APOSTROPHE = "aiueoy"
    private const val VOWELS = "aiueo"

    /** 모두 소문자로 적고, 가나가 아닌 글자는 그대로 둔다. */
    fun convert(kana: String): String {
        val source = KanaToHangul.toKatakana(kana)
        val out = StringBuilder()
        var isDoubled = false
        var index = 0
        while (index < source.length) {
            val pair = if (index + 1 < source.length) digraph[source.substring(index, index + 2)] else null
            val romaji = pair ?: single[source[index].toString()]
            when {
                romaji != null -> {
                    if (isDoubled && romaji.first() !in VOWELS) out.append(if (romaji.startsWith("ch")) 't' else romaji.first())
                    if (index > 0 && source[index - 1] == 'ン' && romaji.first() in NEEDS_APOSTROPHE) out.append('\'')
                    out.append(romaji)
                }
                source[index] == 'ー' -> out.lastOrNull()?.let(LONG::get)?.let { out.setCharAt(out.length - 1, it) }
                source[index] == 'ン' -> out.append('n')
                source[index] != 'ッ' -> out.append(source[index])
            }
            isDoubled = source[index] == 'ッ'
            index += if (pair != null) 2 else 1
        }
        return out.toString()
    }
}
