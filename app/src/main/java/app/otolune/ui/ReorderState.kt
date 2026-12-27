package app.otolune.ui

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.toOffset

/** 길게 눌러 끄는 동안의 상태. 목록과 격자에 똑같이 쓴다. 항목의 키가 문자열 id 여야 한다. */
class ReorderState(private val grid: LazyGridState, private val onMove: (moved: String, target: String) -> Unit) {
    var draggedId by mutableStateOf<String?>(null)
        private set

    /** 끌고 있는 항목의 왼쪽 위. 화면 기준이라 목록이 스크롤돼도 손가락을 따라간다. */
    private var position by mutableStateOf(Offset.Zero)

    private val dragged: LazyGridItemInfo?
        get() = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == draggedId }

    fun start(id: String) {
        draggedId = id
        position = dragged?.offset?.toOffset() ?: Offset.Zero
    }

    fun dragBy(amount: Offset) {
        position += amount
        moveIfOver()
    }

    fun stop() {
        draggedId = null
    }

    /** 원래 자리에서 얼마나 옮겨 그려야 하는지. */
    fun displacement(): Offset = dragged?.let { position - it.offset.toOffset() } ?: Offset.Zero

    /** 끌고 있는 동안 위아래 끝에 닿으면 목록을 계속 밀어 준다. */
    suspend fun scrollAtEdges() {
        while (true) {
            withFrameNanos { }
            val item = dragged ?: continue
            val info = grid.layoutInfo
            val top = position.y - info.viewportStartOffset
            val bottom = position.y + item.size.height - (info.viewportEndOffset - info.afterContentPadding)
            val step = when {
                top < 0 -> top
                bottom > 0 -> bottom
                else -> continue
            }
            if (grid.scrollBy((step * EDGE_SPEED).coerceIn(-MAX_STEP, MAX_STEP)) != 0f) moveIfOver()
        }
    }

    private fun moveIfOver() {
        val item = dragged ?: return
        val center = position + Offset(item.size.width / 2f, item.size.height / 2f)
        val target = grid.layoutInfo.visibleItemsInfo.firstOrNull { other ->
            other.key != item.key && other.key is String && other.key != FIXED_KEY &&
                center.x >= other.offset.x && center.x < other.offset.x + other.size.width &&
                center.y >= other.offset.y && center.y < other.offset.y + other.size.height
        } ?: return
        // 맨 위에 보이는 항목이 바뀌면 목록이 그 항목을 따라 튀므로 지금 위치에 붙들어 둔다.
        if (item.index == grid.firstVisibleItemIndex || target.index == grid.firstVisibleItemIndex) {
            grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        }
        onMove(item.key as String, target.key as String)
    }

    companion object {
        /** 옮길 수 없는 「좋아요 표시한 곡」. */
        const val FIXED_KEY = "liked"
        private const val EDGE_SPEED = 0.12f
        private const val MAX_STEP = 24f
    }
}
