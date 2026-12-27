package app.otolune.reading

import app.otolune.Settings
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** 제목의 한글 발음을 찾는다. 사용자가 고친 값 → 예외 사전 → 자동 변환 순서다. */
class PronunciationStore(
    private val reader: JapaneseReader,
    private val edits: Settings,
    private val options: Settings,
) {
    private val cache = ConcurrentHashMap<String, Optional<String>>()
    private val _revision = MutableStateFlow(0)
    private val _isEnabled = MutableStateFlow(options[ENABLED] != OFF)

    /** 화면에 보일 발음이 달라질 때마다(고치기, 켜고 끄기) 올라간다. */
    val revision: StateFlow<Int> = _revision.asStateFlow()
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    fun setEnabled(isEnabled: Boolean) {
        options.put(mapOf(ENABLED to if (isEnabled) null else OFF))
        _isEnabled.value = isEnabled
        _revision.update { it + 1 }
    }

    /** 발음 표시를 껐거나 일본어 제목이 아니면 null 이다. */
    suspend fun reading(title: String): String? {
        if (!_isEnabled.value || !JapaneseReader.hasJapanese(title)) return null
        edits[JapaneseReader.japanesePart(title)]?.let { return it }
        cache[title]?.let { return it.orElse(null) }
        return withContext(Dispatchers.Default) {
            reader.read(title).also { cache[title] = Optional.ofNullable(it) }
        }
    }

    /** 이미 찾아 둔 발음만 돌려준다. 목록을 스크롤할 때 글자가 늦게 뜨는 것을 막는다. */
    fun cached(title: String): String? = if (_isEnabled.value) known(title) else null

    /** 표시를 꺼도 고치기 창에는 지금 발음을 채운다. */
    fun known(title: String): String? =
        edits[JapaneseReader.japanesePart(title)] ?: cache[title]?.orElse(null)

    /** 빈 값을 넣으면 자동 변환으로 돌아간다. */
    fun edit(title: String, reading: String) {
        val key = JapaneseReader.japanesePart(title).ifEmpty { return }
        edits.put(mapOf(key to reading.trim().ifEmpty { null }))
        _revision.update { it + 1 }
    }

    private companion object {
        const val ENABLED = "enabled"
        const val OFF = "off"
    }
}
