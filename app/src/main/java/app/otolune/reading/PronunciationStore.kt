package app.otolune.reading

import app.otolune.ListedSettings
import app.otolune.Settings
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** 제목의 발음을 찾는다. 사용자가 고친 값 → 예외 사전 → 자동 변환 순서다. */
class PronunciationStore(
    private val reader: JapaneseReader,
    private val edits: ListedSettings,
    private val options: Settings,
    /** 사용자가 고르지 않았을 때 쓸 글자. 앱 언어에 따라 달라진다. */
    private val defaultScript: () -> ReadingScript,
) {
    private val cache = ConcurrentHashMap<Pair<ReadingScript, String>, Optional<String>>()
    private val _revision = MutableStateFlow(0)
    private val _isEnabled = MutableStateFlow(options[ENABLED] != OFF)
    private val _script = MutableStateFlow(currentScript())

    /** 화면에 보일 발음이 달라질 때마다(고치기, 켜고 끄기, 글자 바꾸기) 올라간다. */
    val revision: StateFlow<Int> = _revision.asStateFlow()
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()
    val script: StateFlow<ReadingScript> = _script.asStateFlow()

    fun setEnabled(isEnabled: Boolean) {
        options.put(mapOf(ENABLED to if (isEnabled) null else OFF))
        _isEnabled.value = isEnabled
        _revision.update { it + 1 }
    }

    fun setScript(script: ReadingScript) {
        options.put(mapOf(SCRIPT to script.name))
        refreshScript()
    }

    /** 앱 언어가 바뀌면 부른다. 글자를 직접 골라 두었으면 달라지지 않는다. */
    fun refreshScript() {
        val next = currentScript()
        if (next == _script.value) return
        _script.value = next
        _revision.update { it + 1 }
    }

    private fun currentScript(): ReadingScript =
        ReadingScript.entries.firstOrNull { it.name == options[SCRIPT] } ?: defaultScript()

    /** 발음 표시를 껐거나 일본어 제목이 아니면 null 이다. */
    suspend fun reading(title: String): String? {
        if (!_isEnabled.value || !JapaneseReader.hasJapanese(title)) return null
        return find(title, _script.value)
    }

    /** 제목을 단어로 나눈 풀이. 고쳤거나 정해 둔 발음과 어긋나면 틀린 풀이이므로 나누지 않는다. */
    suspend fun words(title: String): List<WordReading> = withContext(Dispatchers.Default) {
        val script = _script.value
        val words = reader.words(title, script)
        val fixed = edits[editKey(title, script)] ?: reader.fixed(title, script) ?: return@withContext words
        val isSame = lettersOf(words.joinToString("") { it.reading.orEmpty() }) == lettersOf(fixed)
        if (isSame) words else listOf(WordReading(JapaneseReader.japanesePart(title), kana = null, reading = fixed))
    }

    private fun lettersOf(text: String): String = text.filter { it.isLetter() }.lowercase()

    /** 찾기에 쓸 발음. 화면에 무엇을 보이든 한글과 로마자를 모두 준다. */
    suspend fun allReadings(title: String): List<String> =
        if (JapaneseReader.hasJapanese(title)) ReadingScript.entries.mapNotNull { find(title, it) } else emptyList()

    private suspend fun find(title: String, script: ReadingScript): String? {
        edits[editKey(title, script)]?.let { return it }
        cache[script to title]?.let { return it.orElse(null) }
        return withContext(Dispatchers.Default) {
            reader.read(title, script).also { cache[script to title] = Optional.ofNullable(it) }
        }
    }

    /** 이미 찾아 둔 발음만 돌려준다. 목록을 스크롤할 때 글자가 늦게 뜨는 것을 막는다. */
    fun cached(title: String): String? = if (_isEnabled.value) known(title) else null

    /** 표시를 꺼도 고치기 창에는 지금 발음을 채운다. */
    fun known(title: String): String? {
        val script = _script.value
        return edits[editKey(title, script)] ?: cache[script to title]?.orElse(null)
    }

    /** 빈 값을 넣으면 자동 변환으로 돌아간다. */
    fun edit(title: String, reading: String) {
        if (JapaneseReader.japanesePart(title).isEmpty()) return
        edits.put(mapOf(editKey(title, _script.value) to reading.trim().ifEmpty { null }))
        _revision.update { it + 1 }
    }

    /** 직접 고친 발음 전부. */
    fun edits(): Map<String, String> = edits.all()

    /** 백업한 발음을 합친다. 같은 제목이면 백업한 쪽으로 바꾼다. */
    fun restore(readings: Map<String, String>) {
        edits.put(readings)
        _revision.update { it + 1 }
    }

    /** 한글과 로마자는 따로 고친다. 한글은 예전 저장값을 그대로 읽도록 제목만 쓴다. */
    private fun editKey(title: String, script: ReadingScript): String {
        val part = JapaneseReader.japanesePart(title)
        return if (script == ReadingScript.HANGUL) part else "$ROMAJI_PREFIX$part"
    }

    private companion object {
        const val SCRIPT = "script"
        const val ROMAJI_PREFIX = "romaji:"
        const val ENABLED = "enabled"
        const val OFF = "off"
    }
}
