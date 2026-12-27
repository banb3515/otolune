package app.otolune.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.otolune.R
import app.otolune.spotify.Track
import app.otolune.text

private val ROW_SHAPE = RoundedCornerShape(12.dp)

@Composable
fun PlaylistEditScreen(model: AppViewModel, page: Detail.PlaylistEdit) = Column(Modifier.fillMaxSize()) {
    val editor = page.editor
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        ActionIcon(R.drawable.ic_back, stringResource(R.string.back), onClick = model::goBack)
        Text(
            titleWithReading(page.playlist.name),
            Modifier.weight(1f).padding(horizontal = 4.dp),
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    SecondaryText(stringResource(R.string.playlist_edit_hint), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), maxLines = 2)
    val error = editor.error
    when {
        // 다 받기 전에 옮기면 자리가 어긋난다.
        editor.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        error != null -> Column(Modifier.padding(20.dp)) {
            Text(error.text())
            TextButton(onClick = editor::load) { Text(stringResource(R.string.retry)) }
        }
        else -> Slots(model, editor)
    }
}

@Composable
private fun Slots(model: AppViewModel, editor: PlaylistEditor) {
    val grid = rememberLazyGridState()
    val haptics = LocalHapticFeedback.current
    val drag = remember(grid, editor) { ReorderState(grid, onMove = editor::drag) }
    LaunchedEffect(drag.draggedId) { if (drag.draggedId != null) drag.scrollAtEdges() }
    val shown = editor.slots.filter { it.track != null }
    LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize(), state = grid, contentPadding = listPadding()) {
        items(shown, key = { it.id }) { slot ->
            val track = slot.track ?: return@items
            val isDragged = drag.draggedId == slot.id
            val elevation by animateDpAsState(if (isDragged) 14.dp else 0.dp, label = "elevation")
            val place = if (isDragged) {
                Modifier.zIndex(1f).graphicsLayer { translationY = drag.displacement().y }
                    .shadow(elevation, ROW_SHAPE).background(MaterialTheme.colorScheme.surfaceContainerHigh, ROW_SHAPE)
            } else {
                Modifier.animateItem()
            }
            val handle = Modifier.pointerInput(slot.id) {
                detectDragGestures(
                    onDragStart = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        drag.start(slot.id)
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        drag.dragBy(amount)
                    },
                    onDragEnd = {
                        editor.drop(slot.id)
                        drag.stop()
                    },
                    onDragCancel = {
                        editor.cancelDrag()
                        drag.stop()
                    },
                )
            }
            SlotRow(track, place, handle, onStep = { editor.step(slot.id, it) }) {
                model.confirmRemoval(track, editor.copiesOf(track)) { editor.remove(track) }
            }
        }
        if (shown.isEmpty()) {
            item { Text(stringResource(R.string.collection_empty), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun SlotRow(track: Track, modifier: Modifier, handle: Modifier, onStep: (Int) -> Unit, onRemove: () -> Unit) {
    val forward = stringResource(R.string.move_forward)
    val backward = stringResource(R.string.move_backward)
    Row(
        modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp).semantics {
            customActions = listOf(
                CustomAccessibilityAction(forward) { onStep(-1); true },
                CustomAccessibilityAction(backward) { onStep(1); true },
            )
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(handle.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_drag), stringResource(R.string.reorder), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Cover(track.thumbnail, 46.dp)
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(titleWithReading(track.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
            SecondaryText(artistsWithReading(track.artistNames))
        }
        ActionIcon(R.drawable.ic_close, stringResource(R.string.remove_song, track.name), iconSize = 20.dp, onClick = onRemove)
    }
}
