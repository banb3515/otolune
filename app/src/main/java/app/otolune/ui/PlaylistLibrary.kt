package app.otolune.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.otolune.R
import app.otolune.library.LibrarySort
import app.otolune.library.LibraryView
import app.otolune.library.arrange
import app.otolune.library.moving
import app.otolune.spotify.Playlist

private val MENU_SHAPE = RoundedCornerShape(16.dp)

private val GRID_CELL = 150.dp
private val ROW_COVER = 64.dp
private val DRAG_SHAPE = RoundedCornerShape(12.dp)

@Composable
fun LibraryScreen(model: AppViewModel) {
    val view by model.library.view.collectAsState()
    val playlists = model.playlists
    // 정렬하려면 전체가 있어야 하고, 보관함은 길지 않아 끝까지 불러온다.
    LaunchedEffect(playlists.items.size, playlists.isLoading) { if (playlists.error == null) playlists.loadMore() }

    val gridState = rememberLazyGridState()
    val haptics = LocalHapticFeedback.current
    var draft by remember { mutableStateOf<List<String>?>(null) }
    val shownView = draft?.let { view.copy(sort = LibrarySort.CUSTOM, order = it) } ?: view
    // 불러오는 사이에 목록이 바뀌면 같은 플레이리스트가 두 번 올 수 있다.
    val shown = remember(playlists.items, shownView) { shownView.arrange(playlists.items.distinctBy { it.id }) }
    // 다 불러오기 전에 순서를 저장하면 나머지가 모두 맨 위로 올라간다.
    val canReorder = !playlists.isLoading && !playlists.hasMore
    val currentIds by rememberUpdatedState(shown.map { it.id })
    val drag = remember(gridState) {
        ReorderState(gridState, onMove = { moved, target -> draft = currentIds.moving(moved, target) })
    }
    LaunchedEffect(drag.draggedId) { if (drag.draggedId != null) drag.scrollAtEdges() }

    fun move(id: String, step: Int) {
        val target = currentIds.getOrNull(currentIds.indexOf(id) + step) ?: return
        model.library.setOrder(currentIds.moving(id, target))
    }

    val sidePadding = if (view.isGrid) 12.dp else 0.dp
    LazyVerticalGrid(
        columns = if (view.isGrid) GridCells.Adaptive(GRID_CELL) else GridCells.Fixed(1),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(sidePadding, 0.dp, sidePadding, listPadding().calculateBottomPadding()),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            // 격자의 옆 여백만큼 도로 넓혀, 보기 방식을 바꿔도 제목이 움직이지 않는다.
            Column(Modifier.bleed(sidePadding)) {
                ScreenTitle(stringResource(R.string.library)) {
                    ActionIcon(R.drawable.ic_add, stringResource(R.string.playlist_new)) { model.nameNewPlaylist() }
                    SettingsAction(model)
                }
                LibraryToolbar(view, model.library::setSort, model.library::setGrid)
            }
        }
        item(key = ReorderState.FIXED_KEY) {
            LibraryEntry(view.isGrid, stringResource(R.string.liked_songs), countText(model.liked.total), null, isLiked = true, onClick = model::openLiked)
        }
        items(shown, key = { it.id }) { playlist ->
            val isDragged = drag.draggedId == playlist.id
            val lift by animateFloatAsState(if (isDragged) 1.04f else 1f, label = "lift")
            val elevation by animateDpAsState(if (isDragged) 14.dp else 0.dp, label = "elevation")
            val place = if (isDragged) {
                Modifier.zIndex(1f).graphicsLayer {
                    val offset = drag.displacement()
                    translationX = offset.x
                    translationY = offset.y
                }
            } else {
                Modifier.animateItem()
            }
            val surface = if (isDragged) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f), DRAG_SHAPE).frost(DRAG_SHAPE) else Modifier
            val gesture = if (!canReorder) Modifier else Modifier.pointerInput(playlist.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        drag.start(playlist.id)
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        drag.dragBy(amount)
                    },
                    onDragEnd = {
                        draft?.let(model.library::setOrder)
                        draft = null
                        drag.stop()
                    },
                    onDragCancel = {
                        draft = null
                        drag.stop()
                    },
                )
            }
            val forward = stringResource(R.string.move_forward)
            val backward = stringResource(R.string.move_backward)
            val moves = if (!canReorder) Modifier else Modifier.semantics {
                customActions = listOf(
                    CustomAccessibilityAction(forward) { move(playlist.id, -1); true },
                    CustomAccessibilityAction(backward) { move(playlist.id, 1); true },
                )
            }
            val detail = listOfNotNull(countText(playlist.trackCount), playlist.owner?.displayName).joinToString(" · ")
            LibraryEntry(
                view.isGrid,
                playlist.name,
                detail,
                playlist,
                modifier = place.graphicsLayer { scaleX = lift; scaleY = lift }.shadow(elevation, DRAG_SHAPE).then(surface).then(moves),
                gesture = gesture,
            ) { model.openPlaylist(playlist) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            ListFooter(playlists, stringResource(R.string.playlists_empty))
        }
    }
}

private fun Modifier.bleed(side: Dp) = layout { measurable, constraints ->
    val extra = side.roundToPx()
    val placeable = measurable.measure(Constraints.fixedWidth(constraints.maxWidth + extra * 2))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/** 정렬 방식과 보기 방식을 고르는 줄. */
@Composable
private fun LibraryToolbar(view: LibraryView, onSort: (LibrarySort) -> Unit, onGrid: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.pressable(RoundedCornerShape(20.dp), onClickLabel = stringResource(R.string.sort_choose)) { isOpen = true }
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(R.drawable.ic_sort), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(stringResource(view.sort.label), style = MaterialTheme.typography.labelLarge)
        }
        DropdownMenu(
            isOpen,
            onDismissRequest = { isOpen = false },
            modifier = Modifier.glass(LocalScreen.current, MENU_SHAPE, GlassTone.PANEL),
            shape = MENU_SHAPE,
            containerColor = Color.Transparent,
            shadowElevation = 0.dp,
        ) {
            LibrarySort.entries.forEach { sort ->
                val isSelected = sort == view.sort
                val color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(sort.label), color = color, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
                            if (sort == LibrarySort.CUSTOM) SecondaryText(stringResource(R.string.sort_custom_hint))
                        }
                    },
                    trailingIcon = {
                        if (isSelected) Icon(painterResource(R.drawable.ic_check), stringResource(R.string.selected), Modifier.size(20.dp), tint = color)
                    },
                    onClick = {
                        onSort(sort)
                        isOpen = false
                    },
                )
            }
        }
    }
    Spacer(Modifier.weight(1f))
    ActionIcon(
        icon = if (view.isGrid) R.drawable.ic_rows else R.drawable.ic_grid,
        label = if (view.isGrid) stringResource(R.string.view_list) else stringResource(R.string.view_grid),
        iconSize = 22.dp,
        onClick = { onGrid(!view.isGrid) },
    )
}

/** gesture 는 누르기보다 먼저 받아야 해서 modifier 와 따로 받는다. */
@Composable
private fun LibraryEntry(
    isGrid: Boolean,
    title: String,
    detail: String?,
    playlist: Playlist?,
    modifier: Modifier = Modifier,
    gesture: Modifier = Modifier,
    isLiked: Boolean = false,
    onClick: () -> Unit,
) {
    val base = modifier.fillMaxWidth().pressable(DRAG_SHAPE, pressedScale = 0.97f, onClick = onClick).then(gesture)
    if (isGrid) {
        Column(base.padding(8.dp)) {
            BoxWithConstraints {
                if (isLiked) LikedCover(maxWidth, corner = 10.dp) else Cover(playlist?.cover, maxWidth, corner = 10.dp)
            }
            EntryTitles(title, detail, Modifier.padding(top = 8.dp))
        }
    } else {
        Row(
            base.padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isLiked) LikedCover(ROW_COVER) else Cover(playlist?.cover, ROW_COVER)
            EntryTitles(title, detail, Modifier.weight(1f))
        }
    }
}

@Composable
private fun EntryTitles(title: String, detail: String?, modifier: Modifier) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            titleWithReading(title),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!detail.isNullOrEmpty()) SecondaryText(detail)
    }
