package app.otolune.update

import android.util.Log
import app.otolune.Settings
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** GitHub 에 올라온 판. */
data class Release(val version: String, val url: String)

/** 새 판이 나왔는지 GitHub 릴리즈에서 확인한다. 내려받기와 설치는 사용자가 한다. */
class UpdateChecker(
    private val http: OkHttpClient,
    private val settings: Settings,
    val currentVersion: String,
    private val apiUrl: String = API_URL,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class Response(@SerialName("tag_name") val tag: String, @SerialName("html_url") val url: String)

    private val json = Json { ignoreUnknownKeys = true }
    private val _available = MutableStateFlow(stored())
    private val _isDismissed = MutableStateFlow(isStoredDismissed())

    /** 지금보다 새로운 판. 없으면 null 이다. */
    val available: StateFlow<Release?> = _available.asStateFlow()

    /** 홈 화면의 안내를 닫았는지. 더 새로운 판이 나오면 다시 보여 준다. */
    val isDismissed: StateFlow<Boolean> = _isDismissed.asStateFlow()

    private fun stored(): Release? {
        val version = settings[VERSION] ?: return null
        val url = settings[URL] ?: return null
        return Release(version, url).takeIf { isNewer(version, currentVersion) }
    }

    private fun isStoredDismissed() = settings[DISMISSED] != null && settings[DISMISSED] == settings[VERSION]

    /** 앱을 열 때 부른다. 하루에 한 번만 묻고, 실패해도 알리지 않는다. */
    suspend fun checkDaily() {
        val last = settings[CHECKED_AT]?.toLongOrNull() ?: 0
        if (clock() - last in 0 until DAY_MS) return
        try {
            check()
        } catch (e: IOException) {
            Log.w(TAG, "새 버전을 확인하지 못했습니다: ${e.message}")
        }
    }

    /** 새 판이 있으면 그 판을, 없으면 null 을 돌려준다. */
    suspend fun check(): Release? {
        val latest = fetch()
        settings.put(mapOf(CHECKED_AT to clock().toString(), VERSION to latest?.version, URL to latest?.url))
        _available.value = stored()
        _isDismissed.value = isStoredDismissed()
        return _available.value
    }

    fun dismiss() {
        settings.put(mapOf(DISMISSED to settings[VERSION]))
        _isDismissed.value = isStoredDismissed()
    }

    private suspend fun fetch(): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(apiUrl).header("Accept", "application/vnd.github+json").build()
        http.newCall(request).execute().use { response ->
            // 공개된 릴리즈가 하나도 없을 때
            if (response.code == HTTP_NOT_FOUND) return@withContext null
            if (!response.isSuccessful) throw IOException("GitHub ${response.code}")
            val latest = try {
                json.decodeFromString<Response>(response.body.string())
            } catch (e: SerializationException) {
                throw IOException("GitHub 응답을 읽지 못했습니다.", e)
            }
            // 엉뚱한 주소를 열지 않는다.
            if (!latest.url.startsWith(RELEASES_PAGE)) throw IOException("알 수 없는 릴리즈 주소입니다.")
            Release(latest.tag.removePrefix("v"), latest.url)
        }
    }

    companion object {
        private const val TAG = "Updates"
        private const val RELEASES_PAGE = "https://github.com/banb3515/otolune/releases/"
        private const val API_URL = "https://api.github.com/repos/banb3515/otolune/releases/latest"
        private const val HTTP_NOT_FOUND = 404
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val CHECKED_AT = "checked_at"
        private const val VERSION = "version"
        private const val URL = "url"
        private const val DISMISSED = "dismissed"

        /** 0.10.0 은 0.9.0 보다 새롭다. 숫자로 읽을 수 없는 판은 새것으로 보지 않는다. */
        fun isNewer(version: String, current: String): Boolean {
            val next = numbers(version) ?: return false
            val now = numbers(current) ?: return false
            val size = maxOf(next.size, now.size)
            val difference = (0 until size).map { next.getOrElse(it) { 0 } - now.getOrElse(it) { 0 } }.firstOrNull { it != 0 }
            return difference != null && difference > 0
        }

        private fun numbers(version: String): List<Int>? =
            version.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
    }
}
