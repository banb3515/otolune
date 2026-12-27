package app.otolune.library

import app.otolune.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 최근에 찾은 말. 이 휴대폰에만 저장한다. */
class SearchHistory(private val settings: Settings) {
    private val _queries = MutableStateFlow(settings[KEY]?.split(SEPARATOR).orEmpty())
    val queries: StateFlow<List<String>> = _queries.asStateFlow()

    fun add(query: String) {
        val added = query.replace(SEPARATOR, " ").trim()
        if (added.isEmpty()) return
        save((listOf(added) + _queries.value.filterNot { it.equals(added, ignoreCase = true) }).take(MAX_QUERIES))
    }

    fun remove(query: String) = save(_queries.value - query)

    fun clear() = save(emptyList())

    private fun save(queries: List<String>) {
        _queries.value = queries
        settings.put(mapOf(KEY to queries.joinToString(SEPARATOR).ifEmpty { null }))
    }

    companion object {
        const val MAX_QUERIES = 15
        private const val KEY = "queries"
        private const val SEPARATOR = "\n"
    }
}
