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

/** 두 글자열이 닮은 정도. 같으면 1, 전혀 다르면 0 이다. 고친 글자 수로 센다. */
fun similarity(a: String, b: String): Double {
    val longest = maxOf(a.length, b.length)
    if (longest == 0) return 1.0
    var previous = IntArray(b.length + 1) { it }
    var current = IntArray(b.length + 1)
    for (i in 1..a.length) {
        current[0] = i
        for (j in 1..b.length) {
            val change = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = minOf(change, previous[j] + 1, current[j - 1] + 1)
        }
        // 곡마다 도는 자리라 배열을 새로 만들지 않고 바꿔 쓴다.
        previous = current.also { current = previous }
    }
    return 1.0 - previous[b.length].toDouble() / longest
}
