package app.otolune.library

import androidx.annotation.StringRes
import app.otolune.R
import app.otolune.Settings
import app.otolune.spotify.Playlist
import java.text.Collator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LibrarySort(@StringRes val label: Int) {
    SPOTIFY(R.string.sort_spotify),
    NAME(R.string.sort_name),
    OWNER(R.string.sort_owner),
    SIZE(R.string.sort_size),
    CUSTOM(R.string.sort_custom),
}

data class LibraryView(
    val isGrid: Boolean = false,
    val sort: LibrarySort = LibrarySort.SPOTIFY,
    /** 직접 정한 순서대로 늘어놓은 플레이리스트 id. */
    val order: List<String> = emptyList(),
)

/** 보관함을 어떻게 보여 줄지. 앱을 다시 켜도 남는다. */
class LibraryOptions(private val settings: Settings) {
    private val _view = MutableStateFlow(
        LibraryView(
            isGrid = settings[GRID] == ON,
            sort = LibrarySort.entries.firstOrNull { it.name == settings[SORT] } ?: LibrarySort.SPOTIFY,
            order = settings[ORDER]?.split(SEPARATOR)?.filter { it.isNotEmpty() }.orEmpty(),
        ),
    )
    val view: StateFlow<LibraryView> = _view.asStateFlow()

    fun setGrid(isGrid: Boolean) = save(_view.value.copy(isGrid = isGrid))

    fun setSort(sort: LibrarySort) = save(_view.value.copy(sort = sort))

    /** 끌어서 옮기면 어떤 정렬에서든 직접 정한 순서가 된다. */
    fun setOrder(order: List<String>) = save(_view.value.copy(sort = LibrarySort.CUSTOM, order = order))

    private fun save(view: LibraryView) {
        settings.put(
            mapOf(
                GRID to if (view.isGrid) ON else null,
                SORT to view.sort.name,
                ORDER to view.order.joinToString(SEPARATOR),
            ),
        )
        _view.value = view
    }

    private companion object {
        const val GRID = "grid"
        const val SORT = "sort"
        const val ORDER = "order"
        const val ON = "on"
        const val SEPARATOR = ","
    }
}

fun LibraryView.arrange(playlists: List<Playlist>): List<Playlist> {
    val byName = compareBy(Collator.getInstance(), Playlist::name)
    return when (sort) {
        LibrarySort.SPOTIFY -> playlists
        LibrarySort.NAME -> playlists.sortedWith(byName)
        LibrarySort.OWNER -> playlists.sortedWith(
            compareBy<Playlist, String>(Collator.getInstance()) { it.owner?.displayName.orEmpty() }.then(byName),
        )
        LibrarySort.SIZE -> playlists.sortedByDescending { it.trackCount ?: 0 }
        LibrarySort.CUSTOM -> {
            val rank = order.withIndex().associate { (index, id) -> id to index }
            // 순서를 정한 뒤 새로 생긴 플레이리스트는 맨 위에 둔다.
            playlists.sortedBy { rank[it.id] ?: -1 }
        }
    }
}

/** moved 를 target 자리로 옮긴 새 목록. 둘 중 하나라도 없으면 그대로다. */
fun List<String>.moving(moved: String, target: String): List<String> {
    val to = indexOf(target)
    if (to < 0 || moved !in this) return this
    return (this - moved).toMutableList().apply { add(to, moved) }
}
