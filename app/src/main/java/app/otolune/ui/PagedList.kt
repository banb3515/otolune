package app.otolune.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.otolune.Message
import app.otolune.spotify.Page
import app.otolune.userMessage
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 스크롤할 때 이어서 불러오는 목록. */
class PagedList<T : Any>(
    private val scope: CoroutineScope,
    private val fetch: suspend (offset: Int) -> Page<T>,
    private val onLoaded: suspend (List<T>) -> Unit = {},
) {
    var items by mutableStateOf<List<T>>(emptyList())
        private set
    var total by mutableStateOf<Int?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Message?>(null)
        private set
    private var offset = 0
    var hasMore by mutableStateOf(true)
        private set
    private var job: Job? = null

    fun loadMore() {
        if (isLoading || !hasMore) return
        isLoading = true
        error = null
        job = scope.launch {
            val page = try {
                fetch(offset)
            } catch (e: IOException) {
                error = e.userMessage()
                isLoading = false
                return@launch
            }
            val loaded = page.items.filterNotNull()
            offset += page.items.size
            hasMore = page.next != null && page.items.isNotEmpty()
            total = page.total
            items = items + loaded
            isLoading = false
            onLoaded(loaded)
        }
    }

    fun reload() {
        job?.cancel()
        items = emptyList()
        total = null
        offset = 0
        hasMore = true
        isLoading = false
        loadMore()
    }

    /** 서버에 이미 반영한 변경을 다시 받지 않고 목록에만 옮긴다. */
    fun edit(transform: (List<T>) -> List<T>) {
        val next = transform(items)
        val change = next.size - items.size
        offset = (offset + change).coerceAtLeast(0)
        total = total?.plus(change)
        items = next
    }

    fun cancel() = job?.cancel()
}
