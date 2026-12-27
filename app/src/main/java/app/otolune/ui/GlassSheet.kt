package app.otolune.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

private val SHAPE = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/**
 * 뒤의 재생 화면이 흐리게 비치는 아래 창.
 * 절반만 펼친 상태를 두면 내용이 늦게 도착해 길어질 때 창이 절반으로 접혀서, 닫힘과 펼침만 쓴다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onDismissRequest = onDismiss,
    // 넓은 화면에서는 창을 부른 재생 화면 위로만 올라온다.
    modifier = if (LocalIsWide.current) Modifier.overPlayerPane() else Modifier,
    sheetMaxWidth = if (LocalIsWide.current) PLAYER_PANE_WIDTH else BottomSheetDefaults.SheetMaxWidth,
    sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    shape = SHAPE,
    containerColor = Color.Transparent,
    scrimColor = Color.Black.copy(alpha = 0.35f),
    dragHandle = null,
    contentWindowInsets = { WindowInsets(0) },
) {
    // 창이 움직이는 만큼 비치는 자리도 따라가도록 바탕을 내용과 함께 둔다.
    Column(Modifier.fillMaxWidth().glass(LocalScreen.current, SHAPE, GlassTone.PANEL).navigationBarsPadding()) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp, bottom = 14.dp).size(36.dp, 4.dp)
                .background(Color.White.copy(alpha = 0.4f), CircleShape),
        )
        content()
    }
}

/** 가운데에 뜨는 창을 오른쪽 재생 화면 자리로 옮긴다. */
@Composable
private fun Modifier.overPlayerPane(): Modifier {
    val screenWidth = LocalWindowInfo.current.containerSize.width
    return absoluteOffset { IntOffset((screenWidth - PLAYER_PANE_WIDTH.roundToPx()) / 2 - PANE_GAP.roundToPx(), 0) }
}
