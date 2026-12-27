package app.otolune.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.otolune.playback.NowPlaying

/** 이보다 넓으면(폴드를 펼쳤을 때) 탭을 왼쪽에, 재생 화면을 오른쪽에 붙인다. */
private val WIDE_LAYOUT = 720.dp
private val PLAYER_PANE_WIDTH = 380.dp
private val DOCK_GAP = 10.dp

/** 목록 화면의 배경은 글이 많아 재생 화면보다 옅게 번진다. */
private const val PAGE_GLOW = 0.62f
private val TAB_BAR_HEIGHT = TABS_HEIGHT + DOCK_GAP
private val MINI_PLAYER_HEIGHT = 64.dp

@Composable
fun AppShell(
    model: AppViewModel,
    snackbar: SnackbarHostState,
    onLogin: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenSpotify: (String?) -> Unit,
) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    val isLoggedIn by model.auth.isLoggedIn.collectAsState()
    val track by model.playback.state.collectAsState()
    val cover = rememberTrackCover(track)
    val glow = rememberGlow(cover)
    LaunchedEffect(track?.title, track?.artist, track?.shuffle) { track?.let { model.updateNeighbors(it) } }
    // 재생이 끝난 뒤 다음 곡에서 재생 화면이 저절로 열리지 않게 한다.
    LaunchedEffect(track == null) { if (track == null) model.isPlayerOpen = false }
    if (model.canGoBack && isLoggedIn) BackHandler(onBack = model::goBack)
    val screen = rememberBackdrop()
    CompositionLocalProvider(LocalGlow provides glow, LocalScreen provides screen) { BoxWithConstraints(Modifier.fillMaxSize().recordTo(screen)) {
        if (maxWidth >= WIDE_LAYOUT) {
            WideLayout(model, isLoggedIn, track, cover, onLogin, onOpenWeb, onOpenSpotify)
        } else {
            CompactLayout(model, isLoggedIn, track, cover, onLogin, onOpenWeb, onOpenSpotify)
        }
        val lift = if (maxWidth >= WIDE_LAYOUT || model.isPlayerOpen) 0.dp else TAB_BAR_HEIGHT + MINI_PLAYER_HEIGHT
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = lift))
    } }
}

@Composable
private fun CompactLayout(
    model: AppViewModel,
    isLoggedIn: Boolean,
    track: NowPlaying?,
    cover: ImageBitmap?,
    onLogin: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenSpotify: (String?) -> Unit,
) = Box(Modifier.fillMaxSize()) {
    val backdrop = rememberBackdrop()
    // 재생이 끝나 재생 화면이 내려가는 동안에도 마지막 곡을 보여 준다.
    var last by remember { mutableStateOf(track) }
    if (track != null) last = track
    val shown = track ?: last
    val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val tabs = if (isLoggedIn) TAB_BAR_HEIGHT else 0.dp
    val mini = if (track != null) MINI_PLAYER_HEIGHT else 0.dp
    // 재생 화면에 가려진 목록을 TalkBack 이 읽지 않게 한다.
    val covered = if (model.isPlayerOpen && track != null) Modifier.clearAndSetSemantics {} else Modifier
    CompositionLocalProvider(LocalBottomInset provides systemBottom + tabs + mini) {
        Box(covered.fillMaxSize().recordTo(backdrop).ambient(LocalGlow.current, PAGE_GLOW).imePadding()) { MainPane(model, isLoggedIn, onLogin, onOpenWeb) }
    }
    // 유리 아래로 지나가는 목록이 화면 끝에서 살짝 가라앉는다.
    val fade = Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = 0.75f)))
    Box(covered.align(Alignment.BottomCenter).background(fade).padding(top = 20.dp).padding(horizontal = 10.dp)) {
        BottomPanel(model, track, cover, isLoggedIn, backdrop, Modifier.navigationBarsPadding().padding(bottom = DOCK_GAP))
    }
    AnimatedVisibility(
        visible = model.isPlayerOpen && track != null,
        enter = slideInVertically(tween(280)) { it },
        exit = slideOutVertically(tween(220)) { it },
    ) {
        BackHandler(enabled = model.isPlayerOpen) { model.isPlayerOpen = false }
        if (shown != null) {
            Surface(Modifier.fillMaxSize()) {
                PlayerScreen(
                    model,
                    shown,
                    cover,
                    contentInsets = Modifier.systemBarsPadding(),
                    onCollapse = { model.isPlayerOpen = false },
                    onOpenSpotify = onOpenSpotify,
                )
            }
        }
    }
}

@Composable
private fun WideLayout(
    model: AppViewModel,
    isLoggedIn: Boolean,
    track: NowPlaying?,
    cover: ImageBitmap?,
    onLogin: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenSpotify: (String?) -> Unit,
) = Row(Modifier.fillMaxSize().ambient(LocalGlow.current, PAGE_GLOW)) {
    if (isLoggedIn) {
        NavigationRail(containerColor = Color.Transparent) {
            Tab.entries.forEach { tab ->
                NavigationRailItem(
                    selected = model.tab == tab,
                    onClick = { model.selectTab(tab) },
                    icon = { Icon(painterResource(if (model.tab == tab) tab.selectedIcon else tab.icon), contentDescription = null) },
                    label = { Text(tab.label) },
                    colors = NavigationRailItemDefaults.colors(indicatorColor = Color.Transparent),
                )
            }
        }
    }
    Box(Modifier.weight(1f).imePadding()) { MainPane(model, isLoggedIn, onLogin, onOpenWeb) }
    if (track != null) {
        PlayerScreen(
            model,
            track,
            cover,
            Modifier.width(PLAYER_PANE_WIDTH),
            contentInsets = Modifier.systemBarsPadding(),
            onCollapse = null,
            onOpenSpotify = onOpenSpotify,
        )
    }
}

/** depth 가 클수록 안쪽 화면이다. */
private data class PageTarget(val key: String, val depth: Int, val tab: Tab, val detail: Detail?)

private fun pageOf(model: AppViewModel, isLoggedIn: Boolean): PageTarget {
    val detail = model.detail
    return when {
        !isLoggedIn -> PageTarget("login", 0, model.tab, null)
        detail is Detail.Settings -> PageTarget("settings", 1, model.tab, detail)
        detail is Detail.Collection -> PageTarget("collection-${detail.playlist?.id}", 1, model.tab, detail)
        else -> PageTarget("tab-${model.tab}", 0, model.tab, null)
    }
}

@Composable
private fun MainPane(
    model: AppViewModel,
    isLoggedIn: Boolean,
    onLogin: () -> Unit,
    onOpenWeb: (String) -> Unit,
) {
    // 다른 화면에 다녀와도 스크롤 위치가 남는다.
    val saved = rememberSaveableStateHolder()
    AnimatedContent(
        pageOf(model, isLoggedIn),
        Modifier.fillMaxSize(),
        transitionSpec = { pageTransition(initialState.depth, targetState.depth) },
        contentKey = { it.key },
        label = "page",
    ) { page ->
        saved.SaveableStateProvider(page.key) {
            // 플레이리스트 화면은 배경색을 상태 표시줄 뒤까지 칠하려고 여백을 직접 둔다.
            val inset = if (page.detail is Detail.Collection) Modifier else Modifier.statusBarsPadding()
            Box(Modifier.fillMaxSize().then(inset)) {
                when {
                    page.key == "login" -> SettingsScreen(model, isFirstRun = true, onLogin = onLogin, onOpenWeb = onOpenWeb)
                    page.detail is Detail.Settings ->
                        SettingsScreen(model, isFirstRun = false, onLogin = onLogin, onOpenWeb = onOpenWeb)
                    page.detail is Detail.Collection -> CollectionScreen(model, page.detail.playlist, page.detail.tracks)
                    page.tab == Tab.HOME -> HomeScreen(model)
                    page.tab == Tab.SEARCH -> SearchScreen(model)
                    else -> LibraryScreen(model)
                }
            }
        }
    }
}
