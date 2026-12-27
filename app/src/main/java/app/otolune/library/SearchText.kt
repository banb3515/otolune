package app.otolune.library

import java.text.Normalizer

/**
 * 찾기에 쓰도록 글자를 고르게 만든다. 띄어쓰기·장음·센소리처럼 사람마다 다르게 적는 차이를 없앤다.
 * 한글은 자모로 풀려서 「텐고」처럼 덜 친 글자로도 찾는다.
 */
fun searchKey(text: String): String {
    val letters = Normalizer.normalize(text, Normalizer.Form.NFKD).lowercase().filter { it.isLetterOrDigit() }
    return letters.map { SOUND_GROUP[it] ?: it }.joinToString("").replace(LONG_VOWEL) { it.value.take(1) }
}

/** 첫소리의 예사소리와 된소리를 거센소리로 모은다. 東京 을 도쿄·토쿄·또꾜 어느 쪽으로 적어도 찾는다. */
private val SOUND_GROUP = mapOf(
    '\u1100' to '\u110f', '\u1101' to '\u110f',
    '\u1103' to '\u1110', '\u1104' to '\u1110',
    '\u1107' to '\u1111', '\u1108' to '\u1111',
    '\u110c' to '\u110e', '\u110d' to '\u110e',
    '\u110a' to '\u1109',
)

/** 로마자의 장음. Tōkyō, Toukyou, Tokyo 를 같게 본다. */
private val LONG_VOWEL = Regex("ou|oo|uu|ee|aa|ii")
