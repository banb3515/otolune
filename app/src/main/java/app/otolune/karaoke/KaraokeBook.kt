package app.otolune.karaoke

import android.util.Log
import app.otolune.Settings
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 한 회사에서 찾은 결과. 가수까지 맞거나 사용자가 고른 곡이 song 이고, 확실하지 않으면 candidates 만 있다. */
@Serializable
data class KaraokeMatch(val song: KaraokeSong? = null, val candidates: List<KaraokeSong> = emptyList(), val checkedAt: Long = 0)

/** 노래방 번호를 찾아 이 휴대폰에 저장한다. 한 번 찾은 번호는 인터넷 없이도 보인다. */
class KaraokeBook(
    private val source: KaraokeSource,
    private val matcher: KaraokeMatcher,
    private val settings: Settings,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _brands = MutableStateFlow(storedBrands())
    private val _revision = MutableStateFlow(0)

    /** 보여 줄 회사. 곡 제목을 밖으로 보내는 기능이라 처음에는 비어 있고, 비어 있으면 아무것도 묻지 않는다. */
    val brands: StateFlow<Set<KaraokeBrand>> = _brands.asStateFlow()

    /** 사용자가 번호를 고를 때마다 올라간다. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun setBrands(brands: Set<KaraokeBrand>) {
        settings.put(mapOf(BRANDS to brands.joinToString(",") { it.name }.ifEmpty { null }))
        _brands.value = brands
    }

    /** 이미 찾아 둔 결과만 돌려준다. */
    fun saved(title: String, artist: String): Map<KaraokeBrand, KaraokeMatch> =
        _brands.value.mapNotNull { brand -> load(brand, title, artist)?.let { brand to it } }.toMap()

    /** 저장한 것이 모두 쓸 만해서 묻지 않아도 되는지. */
    fun isFresh(title: String, artist: String): Boolean =
        _brands.value.all { brand -> load(brand, title, artist)?.let(::isFresh) == true }

    /** 확인하지 못한 회사는 결과에 없다. */
    suspend fun find(title: String, artist: String): Map<KaraokeBrand, KaraokeMatch> = coroutineScope {
        _brands.value.map { brand -> brand to async { find(brand, title, artist) } }
            .mapNotNull { (brand, match) -> match.await()?.let { brand to it } }.toMap()
    }

    fun pick(brand: KaraokeBrand, title: String, artist: String, song: KaraokeSong) {
        val before = load(brand, title, artist) ?: KaraokeMatch()
        save(brand, title, artist, before.copy(song = song))
        _revision.update { it + 1 }
    }

    private suspend fun find(brand: KaraokeBrand, title: String, artist: String): KaraokeMatch? {
        val saved = load(brand, title, artist)
        if (saved != null && isFresh(saved)) return saved
        val query = KaraokeMatcher.queryFor(title) ?: return KaraokeMatch()
        return try {
            val match = search(brand, query, title, artist)
            // 찾는 사이에 사용자가 고른 번호를 덮어쓰지 않는다.
            load(brand, title, artist)?.takeIf { it.song != null } ?: match.also { save(brand, title, artist, it) }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "${brand.label} 번호를 확인하지 못했습니다: ${e.message}")
            saved
        }
    }

    private suspend fun search(brand: KaraokeBrand, query: String, title: String, artist: String): KaraokeMatch {
        val found = try {
            source.search(brand, query)
        } catch (e: IOException) {
            if (brand != KaraokeBrand.TJ) throw e
            Log.w(TAG, "TJ 홈페이지에서 대신 찾습니다: ${e.message}")
            emptyList()
        }
        val match = matcher.match(title, artist, found).copy(checkedAt = clock())
        if (match.song != null || brand != KaraokeBrand.TJ) return match
        return try {
            matcher.match(title, artist, found + source.searchTj(query)).copy(checkedAt = clock())
        } catch (e: IOException) {
            // 후보라도 보여 주되, 다 확인한 것이 아니므로 다음에 다시 찾는다.
            if (match.candidates.isEmpty()) throw e
            match.copy(checkedAt = 0)
        }
    }

    /** 새 곡이 계속 등록되므로, 정하지 못한 곡은 얼마 뒤 다시 찾는다. */
    private fun isFresh(match: KaraokeMatch): Boolean = match.song != null || clock() - match.checkedAt in 0 until RECHECK_MS

    private fun key(brand: KaraokeBrand, title: String, artist: String) = "song:${brand.name}:$title\n$artist"

    private fun load(brand: KaraokeBrand, title: String, artist: String): KaraokeMatch? =
        settings[key(brand, title, artist)]?.let {
            try {
                json.decodeFromString<KaraokeMatch>(it)
            } catch (e: SerializationException) {
                Log.w(TAG, "저장한 번호를 읽지 못해 다시 찾습니다.", e)
                null
            }
        }

    private fun save(brand: KaraokeBrand, title: String, artist: String, match: KaraokeMatch) =
        settings.put(mapOf(key(brand, title, artist) to json.encodeToString(KaraokeMatch.serializer(), match)))

    private fun storedBrands(): Set<KaraokeBrand> {
        val names = settings[BRANDS].orEmpty().split(",")
        return KaraokeBrand.entries.filterTo(mutableSetOf()) { it.name in names }
    }

    private companion object {
        const val TAG = "Karaoke"
        const val BRANDS = "brands"
        const val RECHECK_MS = 7 * 24 * 60 * 60 * 1000L
    }
}
