package app.otolune.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.otolune.playback.NowPlaying

val TABS_HEIGHT = 56.dp
private val PANEL_SHAPE = RoundedCornerShape(22.dp)

/** 화면 아래에 떠 있는 한 덩어리. 위는 지금 곡, 아래는 메뉴이고 재생 진행선이 둘을 나눈다. */
@Composable
fun BottomPanel(
    model: AppViewModel,
    track: NowPlaying?,
    cover: ImageBitmap?,
    showsTabs: Boolean,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    // 재생이 끝나 접히는 동안에도 마지막 곡을 보여 준다.
    var last by remember { mutableStateOf(track) }
    if (track != null) last = track
    Column(modifier.fillMaxWidth().shadow(18.dp, PANEL_SHAPE).glass(backdrop, PANEL_SHAPE)) {
        AnimatedVisibility(track != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            (track ?: last)?.let { MiniPlayer(model, it, cover) }
        }
        if (showsTabs) {
            Row(Modifier.fillMaxWidth().height(TABS_HEIGHT).selectableGroup()) {
                Tab.entries.forEach { tab -> TabItem(tab, model.tab == tab, Modifier.weight(1f)) { model.selectTab(tab) } }
            }
        }
    }
}

@Composable
fun TabItem(tab: Tab, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val idle = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val color by animateColorAsState(if (isSelected) MaterialTheme.colorScheme.onSurface else idle, label = "tab")
    Column(
        modifier.fillMaxHeight()
            .selectable(isSelected, source, indication = null, role = Role.Tab, onClick = onClick)
            .pressScale(source, 0.88f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Crossfade(isSelected, animationSpec = tween(180), label = "icon") { isOn ->
            Icon(painterResource(if (isOn) tab.selectedIcon else tab.icon), null, Modifier.size(23.dp), tint = color)
        }
        Text(
            stringResource(tab.label),
            color = color,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
