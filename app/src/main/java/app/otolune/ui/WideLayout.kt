package app.otolune.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.library.arrange
import app.otolune.playback.NowPlaying

/** 화면을 셋으로 나눠 쓰는 중인지. 가운데 칸은 휴대폰 화면보다 낮고 넓다. */
val LocalIsWide = staticCompositionLocalOf { false }

val PANE_GAP = 10.dp
val PLAYER_PANE_WIDTH = 364.dp
private val PANE_SHAPE = RoundedCornerShape(24.dp)
private val SIDEBAR_WIDTH = 84.dp
private val SIDEBAR_TAB_HEIGHT = 62.dp
private val SHORTCUT_SIZE = 56.dp
private val SHORTCUT_SHAPE = RoundedCornerShape(14.dp)

/** 폴드를 펼친 화면. 메뉴·목록·재생 화면이 나란히 떠 있다. */
@Composable
fun WideLayout(
    model: AppViewModel,
    isLoggedIn: Boolean,
    track: NowPlaying?,
    cover: ImageBitmap?,
    onLogin: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenSpotify: (String?) -> Unit,
) = Row(
    Modifier.fillMaxSize().ambient(LocalGlow.current, PAGE_GLOW).systemBarsPadding()
        .padding(start = PANE_GAP, end = PANE_GAP, bottom = PANE_GAP),
    horizontalArrangement = Arrangement.spacedBy(PANE_GAP),
) {
    if (isLoggedIn) Sidebar(model)
    Box(Modifier.weight(1f).fillMaxHeight().pane().imePadding()) {
        MainPane(model, isLoggedIn, onLogin, onOpenWeb)
    }
    if (track != null) {
        Box(Modifier.width(PLAYER_PANE_WIDTH).fillMaxHeight().pane()) {
            PlayerScreen(
                model,
                track,
                cover,
                contentInsets = Modifier.padding(vertical = 6.dp),
                onCollapse = null,
                onOpenSpotify = onOpenSpotify,
            )
        }
    }
}

/** 크게 깔리는 칸이라 작은 카드보다 옅게 비춰 글자가 또렷하다. */
private fun Modifier.pane() = clip(PANE_SHAPE).background(Color.White.copy(alpha = 0.035f)).border(1.dp, RIM, PANE_SHAPE)

/** 위는 메뉴, 가운데는 보관함 순서대로 놓인 플레이리스트 바로가기, 맨 아래는 설정이다. */
@Composable
private fun Sidebar(model: AppViewModel) = Column(
    Modifier.width(SIDEBAR_WIDTH).fillMaxHeight().pane().padding(vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Column(Modifier.selectableGroup()) {
        Tab.entries.forEach { tab ->
            TabItem(tab, model.tab == tab, Modifier.fillMaxWidth().height(SIDEBAR_TAB_HEIGHT)) { model.selectTab(tab) }
        }
    }
    Divider()
    Shortcuts(model, Modifier.weight(1f))
    Divider()
    ActionIcon(
        R.drawable.ic_settings,
        stringResource(R.string.settings),
        Modifier.padding(top = 4.dp),
        tint = if (model.detail is Detail.Settings) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        onClick = model::openSettings,
    )
}

@Composable
private fun Divider() = Box(Modifier.size(28.dp, 1.dp).background(Color.White.copy(alpha = 0.16f)))

@Composable
private fun Shortcuts(model: AppViewModel, modifier: Modifier) {
    val view by model.library.view.collectAsState()
    val loaded = model.playlists.items
    val playlists = remember(loaded, view) { view.arrange(loaded.distinctBy { it.id }) }
    val opened = model.detail as? Detail.Collection
    LazyColumn(
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "liked") {
            Shortcut(stringResource(R.string.liked_songs), opened != null && opened.playlist == null, model::openLiked) {
                LikedCover(SHORTCUT_SIZE, corner = 10.dp)
            }
        }
        items(playlists, key = { "playlist-${it.id}" }) { playlist ->
            val isOpened = opened?.playlist?.id == playlist.id
            Shortcut(playlist.name, isOpened, { if (!isOpened) model.openPlaylist(playlist) }, Modifier.animateItem()) {
                Cover(playlist.cover, SHORTCUT_SIZE, corner = 10.dp)
            }
        }
    }
}

@Composable
private fun Shortcut(
    name: String,
    isOpened: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cover: @Composable () -> Unit,
) {
    val ring by animateColorAsState(MaterialTheme.colorScheme.primary.copy(alpha = if (isOpened) 1f else 0f), label = "ring")
    Box(
        modifier.pressable(SHORTCUT_SHAPE, onClick = onClick).border(2.dp, ring, SHORTCUT_SHAPE).padding(4.dp)
            .semantics {
                contentDescription = name
                selected = isOpened
            },
    ) { cover() }
}
