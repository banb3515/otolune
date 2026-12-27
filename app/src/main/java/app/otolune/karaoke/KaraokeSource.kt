package app.otolune.karaoke

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

enum class KaraokeBrand(val label: String, val code: String) {
    TJ("TJ", "tj"),
    KY("KY", "kumyoung"),
}

@Serializable
data class KaraokeSong(@SerialName("no") val number: String = "", val title: String = "", val singer: String = "")

/** 제목으로 노래방 번호를 찾는 곳. 두 회사 모두 공개 API 가 없어 공개된 비공식 API 를 쓴다. */
class KaraokeSource(
    http: OkHttpClient,
    private val apiUrl: HttpUrl = "https://api.manana.kr/karaoke/".toHttpUrl(),
    private val tjUrl: HttpUrl = "https://www.tjmedia.com/song/accompaniment_search".toHttpUrl(),
) {
    private val http = http.newBuilder().callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    suspend fun search(brand: KaraokeBrand, query: String): List<KaraokeSong> {
        val url = apiUrl.newBuilder().addPathSegment("song").addPathSegment(query).addPathSegment("${brand.code}.json").build()
        val body = get(url)
        return try {
            json.decodeFromString<List<KaraokeSong>>(body).filter { it.number.isNotBlank() }
        } catch (e: SerializationException) {
            throw IOException("노래방 번호 응답을 읽지 못했습니다.", e)
        }
    }

    /** 위 API 에는 TJ 곡이 일부 빠져 있어, 거기서 못 찾은 곡만 TJ 홈페이지에서 찾는다. */
    suspend fun searchTj(query: String): List<KaraokeSong> {
        val url = tjUrl.newBuilder()
            .addQueryParameter("pageNo", "1").addQueryParameter("pageRowCnt", "100")
            .addQueryParameter("strSotrGubun", "ASC").addQueryParameter("strSortType", "")
            .addQueryParameter("nationType", "").addQueryParameter("strType", "1")
            .addQueryParameter("searchTxt", query).build()
        val body = get(url)
        val songs = parseTj(body)
        if (songs.isEmpty() && NO_RESULT !in body) throw IOException("TJ 홈페이지 응답을 읽지 못했습니다.")
        return songs
    }

    private suspend fun get(url: HttpUrl): String = runInterruptible(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("${url.host} ${response.code}")
            response.body.string()
        }
    }

    companion object {
        private const val TIMEOUT_SECONDS = 10L
        private const val NO_RESULT = "검색 결과를 찾을 수 없습니다"
        private const val ROW = "class=\"num2\">"
        private val TITLE = Regex("""title3.*?<p class="[^"]*">\s*<span[^>]*>(.*?)</span>\s*</p>""", RegexOption.DOT_MATCHES_ALL)
        private val SINGER = Regex("""singer"[^>]*>\s*<p>\s*<span[^>]*>(.*?)</span>\s*</p>""", RegexOption.DOT_MATCHES_ALL)
        private val TAG = Regex("<[^>]+>")
        private val ENTITIES = listOf("&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&#039;" to "'", "&amp;" to "&")

        /** 화면이 바뀌어 읽지 못하는 줄은 건너뛴다. */
        fun parseTj(html: String): List<KaraokeSong> = html.split(ROW).drop(1).mapNotNull { row ->
            val number = row.takeWhile { it.isDigit() }.ifEmpty { return@mapNotNull null }
            val title = TITLE.find(row) ?: return@mapNotNull null
            val singer = SINGER.find(row) ?: return@mapNotNull null
            KaraokeSong(number, text(title.groupValues[1]), text(singer.groupValues[1]))
        }

        private fun text(html: String): String =
            ENTITIES.fold(html.replace(TAG, "")) { text, (entity, char) -> text.replace(entity, char) }.trim { it.isWhitespace() || it == '\u200B' }
    }
}
