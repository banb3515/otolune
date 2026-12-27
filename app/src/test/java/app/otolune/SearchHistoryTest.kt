package app.otolune

import app.otolune.library.SearchHistory
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {
    private val settings = MemorySettings()
    private val history = SearchHistory(settings)

    @Test
    fun `최근에 찾은 말이 앞에 오고 앱을 다시 켜도 남는다`() {
        history.add("텐고쿠")
        history.add(" ado ")
        assertEquals(listOf("ado", "텐고쿠"), history.queries.value)
        assertEquals(listOf("ado", "텐고쿠"), SearchHistory(settings).queries.value)
    }

    @Test
    fun `같은 말은 대소문자가 달라도 한 번만 남는다`() {
        listOf("Ado", "yoasobi", "ado").forEach(history::add)
        assertEquals(listOf("ado", "yoasobi"), history.queries.value)
    }

    @Test
    fun `빈 말은 남기지 않고 오래된 것부터 버린다`() {
        history.add("  ")
        repeat(SearchHistory.MAX_QUERIES + 2) { history.add("곡 $it") }
        assertEquals(SearchHistory.MAX_QUERIES, history.queries.value.size)
        assertEquals("곡 2", history.queries.value.last())
    }

    @Test
    fun `하나만 지우거나 모두 지운다`() {
        listOf("a", "b", "c").forEach(history::add)
        history.remove("b")
        assertEquals(listOf("c", "a"), SearchHistory(settings).queries.value)
        history.clear()
        assertEquals(emptyList<String>(), SearchHistory(settings).queries.value)
    }
}
