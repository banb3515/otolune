package app.otolune.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.otolune.playback.NowPlaying
import kotlin.math.roundToInt

/** 이보다 넓으면(폴드를 펼쳤을 때) WideLayout 을 쓴다. */
private val WIDE_LAYOUT = 720.dp

private val DOCK_GAP = 10.dp

/** 목록 화면의 배경은 글이 많아 재생 화면보다 옅게 번진다. */
const val PAGE_GLOW = 0.62f
private val TAB_BAR_HEIGHT = TABS_HEIGHT + DOCK_GAP
private val MINI_PLAYER_HEIGHT = 64.dp
private val PLAYER_SHAPE = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
private val BEHIND_BLUR = 24.dp
private const val BEHIND_DIM = 0.45f

@Composable
fun AppShell(
    model: AppViewModel,
    snackbar: SnackbarHostState,
    onLogin: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenSpotify: (String?) -> Unit,
) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    val isLoggedIn by model.auth.isLoggedIn.collectAsState()
    val track by model.playback.shown.collectAsState()
    val live by model.playback.state.collectAsState()
    val cover = rememberTrackCover(track)
    val glow = rememberGlow(cover)
    LaunchedEffect(track?.title, track?.artist, track?.shuffle) { track?.let { model.updateNeighbors(it) } }
    // 재생이 끝난 뒤 다음 곡에서 재생 화면이 저절로 열리지 않게 한다.
    LaunchedEffect(track == null) { if (track == null) model.isPlayerOpen = false }
    if (model.canGoBack && isLoggedIn) BackHandler(onBack = model::goBack)
    val screen = rememberBackdrop()
    val languageFade = remember(screen) { LanguageFade(screen) }
    CompositionLocalProvider(
        LocalGlow provides glow,
        LocalScreen provides screen,
        LocalLanguageFade provides languageFade,
    ) { BoxWithConstraints(Modifier.fillMaxSize().recordTo(screen)) {
        val playing = track
        val pose = rememberDeskPose(isEnabled = live != null, width = maxWidth, height = maxHeight)
        // 닫으면 폈다가 다시 접을 때까지 뜨지 않는다.
        var isDeskClosed by remember(pose == null) { mutableStateOf(false) }
        val isDesk = pose != null && playing != null && !isDeskClosed
        if (pose != null && playing != null && !isDeskClosed) {
            BackHandler { isDeskClosed = true }
            DeskScreen(model, playing, cover, pose) { isDeskClosed = true }
        } else if (maxWidth >= WIDE_LAYOUT) {
            CompositionLocalProvider(LocalIsWide provides true) {
                WideLayout(model, isLoggedIn, track, cover, onLogin, onOpenWeb, onOpenSpotify)
            }
        } else {
            CompactLayout(model, isLoggedIn, track, cover, onLogin, onOpenWeb, onOpenSpotify)
        }
        val lift = if (isDesk || maxWidth >= WIDE_LAYOUT || model.isPlayerOpen) 0.dp else TAB_BAR_HEIGHT + MINI_PLAYER_HEIGHT
        TrackMenus(model, onLogin)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = lift))
    } }
    LanguageFadeOverlay(languageFade)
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
    val scope = rememberCoroutineScope()
    val isOpen = model.isPlayerOpen && track != null
    val sheet = remember { PlayerSheet(scope, isOpen) }
    LaunchedEffect(isOpen) { sheet.settle(isOpen) }
    val isPlayerVisible by remember(sheet) { derivedStateOf { sheet.hidden < 1f } }
    Box(Modifier.fillMaxSize().behind(sheet)) {
        CompositionLocalProvider(LocalBottomInset provides systemBottom + tabs + mini) {
            Box(covered.fillMaxSize().recordTo(backdrop).ambient(LocalGlow.current, PAGE_GLOW).imePadding()) { MainPane(model, isLoggedIn, onLogin, onOpenWeb) }
        }
        // 유리 아래로 지나가는 목록이 화면 끝에서 살짝 가라앉는다.
        val fade = Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = 0.75f)))
        Box(covered.align(Alignment.BottomCenter).background(fade).padding(top = 20.dp).padding(horizontal = 10.dp)) {
            BottomPanel(model, track, cover, isLoggedIn, backdrop, Modifier.navigationBarsPadding().padding(bottom = DOCK_GAP))
        }
    }
    if (shown != null && (isPlayerVisible || isOpen)) {
        BackHandler(enabled = isOpen) { model.isPlayerOpen = false }
        // 끌어내리는 동안에만 모서리가 둥글다.
        val isMoving by remember(sheet) { derivedStateOf { sheet.hidden > 0f } }
        Surface(
            Modifier.fillMaxSize().slideWith(sheet),
            shape = if (isMoving) PLAYER_SHAPE else RectangleShape,
        ) {
            PlayerScreen(
                model,
                shown,
                cover,
                contentInsets = Modifier.systemBarsPadding(),
                onCollapse = { model.isPlayerOpen = false },
                onOpenSpotify = onOpenSpotify,
                sheet = sheet,
                onRelease = { velocity ->
                    val staysOpen = track != null && sheet.staysOpen(velocity)
                    model.isPlayerOpen = staysOpen
                    sheet.settle(staysOpen)
                },
            )
        }
    }
}

/** 처음 그릴 때부터 제자리에 놓이도록 크기를 재면서 바로 옮긴다. */
private fun Modifier.slideWith(sheet: PlayerSheet): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    sheet.height = placeable.height
    layout(placeable.width, placeable.height) { placeable.place(0, (sheet.hidden * placeable.height).roundToInt()) }
}

/** 재생 화면이 덮은 만큼 뒤를 흐리고 어둡게 한다. 다 덮으면 보이지 않으므로 그리지 않는다. */
private fun Modifier.behind(sheet: PlayerSheet): Modifier = drawWithContent {
    if (sheet.hidden == 0f) return@drawWithContent
    drawContent()
    drawRect(Color.Black.copy(alpha = BEHIND_DIM * (1f - sheet.hidden)))
}.graphicsLayer {
    val radius = BEHIND_BLUR.toPx() * (1f - sheet.hidden)
    renderEffect = if (radius < 1f) null else BlurEffect(radius, radius, TileMode.Clamp)
}

/** depth 가 클수록 안쪽 화면이다. */
private data class PageTarget(val key: String, val depth: Int, val tab: Tab, val detail: Detail?)

private fun pageOf(model: AppViewModel, isLoggedIn: Boolean): PageTarget {
    val detail = model.detail
    return when {
        !isLoggedIn -> PageTarget("login", 0, model.tab, null)
        detail != null -> PageTarget(detail.key, model.depth, model.tab, detail)
        else -> PageTarget("tab-${model.tab}", 0, model.tab, null)
    }
}

@Composable
fun MainPane(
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
            // 표지 색을 상태 표시줄 뒤까지 칠하는 화면은 여백을 직접 둔다.
            val isTinted = page.detail is Detail.Collection || page.detail is Detail.AlbumPage || page.detail is Detail.ArtistPage
            val inset = if (isTinted) Modifier else Modifier.statusBarsPadding()
            Box(Modifier.fillMaxSize().then(inset)) {
                when {
                    page.key == "login" -> SettingsScreen(model, isFirstRun = true, onLogin = onLogin, onOpenWeb = onOpenWeb)
                    page.detail is Detail.Settings ->
                        SettingsScreen(model, isFirstRun = false, onLogin = onLogin, onOpenWeb = onOpenWeb)
                    page.detail is Detail.Collection -> CollectionScreen(model, page.detail)
                    page.detail is Detail.AlbumPage -> AlbumScreen(model, page.detail)
                    page.detail is Detail.ArtistPage -> ArtistScreen(model, page.detail)
                    page.detail is Detail.PlaylistEdit -> PlaylistEditScreen(model, page.detail)
                    page.tab == Tab.HOME -> HomeScreen(model, onOpenWeb)
                    page.tab == Tab.SEARCH -> SearchScreen(model)
                    else -> LibraryScreen(model)
                }
            }
        }
    }
}
