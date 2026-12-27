package app.otolune.ui

import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

private val ROW = 46.dp
private const val VISIBLE_ROWS = 5

/** 끝없이 도는 것처럼 보이도록 같은 숫자를 이만큼 되풀이한다. */
private const val LAPS = 400

/** 위아래로 굴려 0 부터 count - 1 까지의 숫자를 고르는 휠. 가운데 줄이 선택한 값이다. */
@Composable
fun TimeWheel(count: Int, value: Int, unit: String, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    val list = rememberLazyListState(LAPS / 2 * count + value - VISIBLE_ROWS / 2)
    val haptics = LocalHapticFeedback.current
    val report by rememberUpdatedState(onChange)
    fun centered(): Int = (list.firstVisibleItemIndex + VISIBLE_ROWS / 2 + if (list.isPastHalf()) 1 else 0) % count
    LaunchedEffect(list) {
        snapshotFlow { centered() }.distinctUntilChanged().drop(1).collect {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            report(it)
        }
    }
    val scroll = Modifier.clearAndSetSemantics {
        contentDescription = unit
        stateDescription = "$value$unit"
        progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..(count - 1).toFloat(), count - 2)
        setProgress { target ->
            list.requestScrollToItem(LAPS / 2 * count + target.toInt().coerceIn(0, count - 1) - VISIBLE_ROWS / 2)
            true
        }
    }
    Box(modifier.height(ROW * VISIBLE_ROWS).then(scroll), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(ROW).frost(RoundedCornerShape(14.dp)))
        LazyColumn(state = list, flingBehavior = rememberSnapFlingBehavior(list), modifier = Modifier.fillMaxWidth()) {
            items(LAPS * count) { index ->
                Box(
                    Modifier.fillMaxWidth().height(ROW).graphicsLayer {
                        // 가운데에서 멀수록 작고 옅어져 둥근 휠처럼 보인다.
                        val rows = (index - list.firstVisibleItemIndex) - list.firstVisibleItemScrollOffset / size.height
                        val far = (abs(rows - VISIBLE_ROWS / 2) / (VISIBLE_ROWS / 2f)).coerceIn(0f, 1f)
                        alpha = 1f - 0.8f * far
                        scaleX = 1f - 0.28f * far
                        scaleY = scaleX
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${index % count}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Text(unit, Modifier.offset(x = 40.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun LazyListState.isPastHalf(): Boolean {
    val height = layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: return false
    return firstVisibleItemScrollOffset > height / 2
}
