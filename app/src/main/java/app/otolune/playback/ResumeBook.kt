package app.otolune.playback

import android.util.Log
import app.otolune.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 플레이리스트나 앨범에서 마지막으로 듣던 자리. */
@Serializable
data class ResumePoint(val contextUri: String, val trackUri: String, val title: String, val positionMs: Long)

/** 플레이리스트와 앨범마다 듣던 자리를 이 휴대폰에만 적어 둔다. */
class ResumeBook(private val settings: Settings) {
    private val json = Json { ignoreUnknownKeys = true }
    /** 오래된 것부터. 목록마다 최근에 듣던 곡이 몇 개씩 있다. */
    private val trail = MutableStateFlow(stored())
    private val _points = MutableStateFlow(latest(trail.value))

    /** 목록 주소 → 듣던 자리. */
    val points: StateFlow<Map<String, ResumePoint>> = _points.asStateFlow()

    /** 오래 듣지 않은 목록부터 잊는다. */
    fun save(point: ResumePoint) {
        if (_points.value[point.contextUri] == point) return
        val (own, others) = trail.value.partition { it.contextUri == point.contextUri }
        val kept = others.map { it.contextUri }.distinct().takeLast(MAX_CONTEXTS - 1).toSet()
        store(others.filter { it.contextUri in kept } + (own.filterNot { it.trackUri == point.trackUri } + point).takeLast(MAX_TRAIL))
    }

    /** 목록에 없는 곡이었으면 지우고, 그 앞에 듣던 자리로 돌아간다. */
    fun remove(point: ResumePoint) =
        store(trail.value.filterNot { it.contextUri == point.contextUri && it.trackUri == point.trackUri })

    private fun store(points: List<ResumePoint>) {
        trail.value = points
        _points.value = latest(points)
        settings.put(mapOf(POINTS to json.encodeToString(points)))
    }

    private fun latest(points: List<ResumePoint>) = points.associateBy { it.contextUri }

    private fun stored(): List<ResumePoint> = try {
        settings[POINTS]?.let { json.decodeFromString<List<ResumePoint>>(it) }.orEmpty()
    } catch (e: SerializationException) {
        Log.w("ResumeBook", "듣던 자리를 읽지 못했습니다.", e)
        emptyList()
    }

    private companion object {
        const val POINTS = "points"
        const val MAX_CONTEXTS = 100

        /** Spotify 앱에서 다음 곡에 넣은 곡은 목록의 곡과 구별되지 않아, 이어 듣지 못하면 앞 곡을 쓴다. */
        const val MAX_TRAIL = 5
    }
}
