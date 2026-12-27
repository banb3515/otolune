package app.otolune.ui

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.otolune.R
import app.otolune.playback.NowPlaying
import app.otolune.spotify.Device
import app.otolune.text
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TICK_MS = 500L
private const val PAUSED_COVER_SCALE = 0.84f

/** 제목·조작이 차지하는 높이. 남는 만큼만 표지를 키운다. */
private val CONTROLS_HEIGHT = 372.dp
private val DISMISS_DISTANCE = 120.dp

@Composable
fun rememberPosition(track: NowPlaying): Long {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(track) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            if (!track.isPlaying) break
            delay(TICK_MS)
        }
    }
    return track.positionAt(now)
}

private fun formatTime(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

@Composable
fun ProgressTrack(fraction: Float, height: Dp, modifier: Modifier = Modifier) = Box(
    modifier.fillMaxWidth().height(height).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)),
) {
    Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Color.White.copy(alpha = 0.92f)))
}

/**
 * onCollapse 가 null 이면 넓은 화면에서 옆에 붙어 있는 재생 화면이다.
 * contentInsets 는 바탕색은 화면 끝까지 두고 내용만 시스템 막대를 피하게 한다.
 */
@Composable
fun PlayerScreen(
    model: AppViewModel,
    track: NowPlaying,
    cover: ImageBitmap?,
    modifier: Modifier = Modifier,
    contentInsets: Modifier,
    onCollapse: (() -> Unit)?,
    onOpenSpotify: (String?) -> Unit,
) {
    val dismissPx = with(LocalDensity.current) { DISMISS_DISTANCE.toPx() }
    val scope = rememberCoroutineScope()
    val dragged = remember { Animatable(0f) }
    val dragState = rememberDraggableState { scope.launch { dragged.snapTo((dragged.value + it).coerceAtLeast(0f)) } }
    BoxWithConstraints(
        modifier.offset { IntOffset(0, dragged.value.roundToInt()) }.fillMaxSize().clipToBounds()
            .ambient(LocalGlow.current, strength = 1f)
            .draggable(
                dragState,
                Orientation.Vertical,
                enabled = onCollapse != null,
                onDragStopped = { if (dragged.value > dismissPx) onCollapse?.invoke() else dragged.animateTo(0f) },
            )
            .then(contentInsets).padding(horizontal = 24.dp),
    ) {
        val coverSize = min(maxWidth, maxHeight - CONTROLS_HEIGHT).coerceIn(120.dp, 460.dp)
        PlayerContent(model, track, cover, coverSize, onCollapse, onOpenSpotify)
    }
}

@Composable
private fun PlayerContent(
    model: AppViewModel,
    track: NowPlaying,
    cover: ImageBitmap?,
    coverSize: Dp,
    onCollapse: (() -> Unit)?,
    onOpenSpotify: (String?) -> Unit,
) = Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
    var isEditing by remember { mutableStateOf(false) }
    val showsReading by model.pronunciation.isEnabled.collectAsState()
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onCollapse != null) ActionIcon(R.drawable.ic_collapse, stringResource(R.string.collapse), iconSize = 30.dp, onClick = onCollapse)
        val menuTrack = remember(track.uri) { track.asTrack() }
        Box(Modifier.weight(1f)) {
            val album = menuTrack?.takeIf { track.album.isNotEmpty() }
            val open = if (album == null) Modifier else Modifier.pressable(
                CircleShape,
                onClickLabel = stringResource(R.string.go_to_album),
            ) { model.openAlbumOf(album) }
            SecondaryText(titleWithReading(track.album), open.padding(horizontal = 8.dp, vertical = 12.dp))
        }
        // 휴대폰 세션이 곡 주소를 주지 않으면 메뉴로 할 수 있는 일이 발음 고치기뿐이다.
        if (menuTrack == null && showsReading) {
            ActionIcon(R.drawable.ic_edit, stringResource(R.string.edit_reading), iconSize = 20.dp, onClick = { isEditing = true })
        }
        ActionIcon(R.drawable.ic_open, stringResource(R.string.open_in_spotify), iconSize = 20.dp, onClick = { onOpenSpotify(track.uri) })
        if (menuTrack != null) {
            ActionIcon(R.drawable.ic_more, stringResource(R.string.more_options), onClick = { model.menu = TrackMenu(menuTrack) })
        }
    }
    // 멈추면 표지가 물러나 재생 여부가 한눈에 보인다.
    val scale by animateFloatAsState(
        if (track.isPlaying) 1f else PAUSED_COVER_SCALE,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow),
        label = "cover",
    )
    Spacer(Modifier.weight(1f))
    CoverPager(model, track, cover, coverSize) { scale }
    Spacer(Modifier.weight(1f))
    PlayerTitles(model, track)
    SeekBar(track, model::seek)
    PlayerControls(model, track)
    PlayerFooter(model, track)
    if (isEditing) EditReadingDialog(track.title) { isEditing = false }
}

@Composable
private fun PlayerTitles(model: AppViewModel, track: NowPlaying) = Row(
    Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
) {
    val liked by model.playback.liked.collectAsState()
    AnimatedContent(
        track.title to track.artist,
        Modifier.weight(1f),
        transitionSpec = { titleSwap() },
        label = "titles",
    ) { (title, artist) ->
        val shown = remember(track.uri) { track.asTrack() }
        TitleLines(title, artist, onArtist = shown?.let { { name -> model.openArtistOf(it, name) } })
    }
    val uri = track.uri
    val isLiked = liked[uri]
    if (uri != null && isLiked != null) LikeIcon(isLiked, iconSize = 28.dp) { model.toggleLike(uri) }
}

@Composable
private fun TitleLines(title: String, artist: String, onArtist: ((String) -> Unit)?) = Column(Modifier.animateContentSize()) {
    Text(title, Modifier.basicMarquee(), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
    rememberReading(title)?.let {
        Text(
            it,
            Modifier.basicMarquee(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
    Text(
        artistsWithReading(artist, onArtist),
        Modifier.padding(vertical = 4.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 평소에는 가는 막대만 있고, 끌 때 굵어진다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(track: NowPlaying, onSeek: (Long) -> Unit) = Column(Modifier.padding(top = 6.dp)) {
    val label = stringResource(R.string.position)
    val position = rememberPosition(track)
    val duration = track.durationMs.coerceAtLeast(1).toFloat()
    val state = remember(track.title, duration) { SliderState(position.toFloat(), 0, 0f..duration) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(position, isDragging) { if (!isDragging) state.value = position.toFloat() }
    val thickness by animateDpAsState(if (isDragging) 12.dp else 6.dp, label = "seek")
    Slider(
        state = state,
        onValueChange = {
            isDragging = true
            state.value = it
        },
        onValueChangeFinished = {
            onSeek(state.value.toLong())
            isDragging = false
        },
        enabled = track.durationMs > 0,
        thumb = { Spacer(Modifier.size(1.dp)) },
        track = { ProgressTrack(it.value / duration, thickness) },
        modifier = Modifier.semantics { contentDescription = label },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TimeText(formatTime(state.value.toLong()))
        TimeText(formatTime(track.durationMs))
    }
}

@Composable
private fun TimeText(text: String) = Text(
    text,
    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
)

@Composable
private fun PlayerControls(model: AppViewModel, track: NowPlaying) = Row(
    Modifier.fillMaxWidth().padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
) {
    val isLoggedIn by model.auth.isLoggedIn.collectAsState()
    val active = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    // 셔플·반복은 Web API 로만 바꿀 수 있다.
    if (isLoggedIn) {
        val isShuffled = track.shuffle == true
        ActionIcon(
            R.drawable.ic_shuffle,
            if (isShuffled) stringResource(R.string.shuffle_off) else stringResource(R.string.shuffle_on),
            tint = if (isShuffled) active else idle,
            onClick = model::toggleShuffle,
        )
    } else {
        Spacer(Modifier.size(48.dp))
    }
    ActionIcon(R.drawable.ic_previous, stringResource(R.string.previous), Modifier.size(60.dp), iconSize = 42.dp, onClick = model::previous)
    val playSource = remember { MutableInteractionSource() }
    FilledIconButton(
        onClick = model::togglePlay,
        interactionSource = playSource,
        modifier = Modifier.pressScale(playSource).size(72.dp),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.onSurface,
            contentColor = MaterialTheme.colorScheme.background,
        ),
    ) {
        AnimatedContent(track.isPlaying, transitionSpec = { iconSwap() }, label = "play") { isPlaying ->
            Icon(
                painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = if (isPlaying) stringResource(R.string.pause) else stringResource(R.string.play),
                modifier = Modifier.size(40.dp),
            )
        }
    }
    ActionIcon(R.drawable.ic_next, stringResource(R.string.next), Modifier.size(60.dp), iconSize = 42.dp, onClick = model::next)
    if (isLoggedIn) {
        ActionIcon(
            if (track.repeat == "track") R.drawable.ic_repeat_one else R.drawable.ic_repeat,
            when (track.repeat) {
                "track" -> stringResource(R.string.repeating_track)
                "context" -> stringResource(R.string.repeating_all)
                else -> stringResource(R.string.repeating_none)
            },
            tint = if (track.repeat == "track" || track.repeat == "context") active else idle,
            onClick = model::cycleRepeat,
        )
    } else {
        Spacer(Modifier.size(48.dp))
    }
}

private enum class Sheet { DEVICES, TIMER, QUEUE }

/** 다음 곡 창의 높이. 처음부터 정해 두어 목록이 도착해도 창이 움직이지 않는다. */
private const val QUEUE_SHEET_HEIGHT = 0.72f

@Composable
private fun PlayerFooter(model: AppViewModel, track: NowPlaying) = Row(
    Modifier.fillMaxWidth().height(56.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
) {
    val isLoggedIn by model.auth.isLoggedIn.collectAsState()
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    val timer = timerLabel(model.sleepTimer)
    if (isLoggedIn) {
        Box(Modifier.weight(1f)) {
            FooterButton(deviceIcon(track.deviceType), track.deviceName ?: stringResource(R.string.device)) { sheet = Sheet.DEVICES }
        }
    }
    FooterButton(R.drawable.ic_timer, timer ?: stringResource(R.string.timer), isOn = timer != null) { sheet = Sheet.TIMER }
    if (isLoggedIn) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            FooterButton(R.drawable.ic_list, stringResource(R.string.up_next)) { sheet = Sheet.QUEUE }
        }
    }
    sheet?.let { open ->
        GlassSheet(onDismiss = { sheet = null }) {
            when (open) {
                Sheet.TIMER -> TimerSheet(model.sleepTimer, track) { sheet = null }
                Sheet.DEVICES -> DeviceSheet(model) { sheet = null }
                Sheet.QUEUE -> QueueSheet(model)
            }
        }
    }
}

@Composable
private fun FooterButton(icon: Int, label: String, isOn: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    TextButton(onClick = onClick, interactionSource = source, modifier = Modifier.pressScale(source, 0.94f)) {
        val color = if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp), tint = color)
        Text(label, Modifier.padding(start = 8.dp), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DeviceSheet(model: AppViewModel, onDone: () -> Unit) = SheetList(
    title = stringResource(R.string.device_title),
    emptyText = stringResource(R.string.device_empty),
    load = model::devices,
) { device ->
    val color = if (device.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth()
            .pressable(pressedScale = 0.98f, enabled = !device.isRestricted) { model.transferTo(device); onDone() }
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(deviceIcon(device.type)), contentDescription = null, Modifier.size(26.dp), tint = color)
        Column(Modifier.weight(1f)) {
            Text(device.name, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (device.isActive) SecondaryText(stringResource(R.string.device_active))
        }
    }
    if (device.isActive && device.supportsVolume && !device.isRestricted) VolumeSlider(device) { model.setVolume(device, it) }
}

/** 재생 중인 기기의 음량. 손을 뗄 때 한 번만 보낸다. */
@Composable
private fun VolumeSlider(device: Device, onChange: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    var percent by remember(device.id) { mutableFloatStateOf((device.volumePercent ?: 0).toFloat()) }
    val label = stringResource(R.string.volume)
    Icon(painterResource(R.drawable.ic_volume), contentDescription = null, Modifier.size(26.dp))
    Slider(
        value = percent,
        onValueChange = { percent = it },
        onValueChangeFinished = { onChange(percent.roundToInt()) },
        valueRange = 0f..100f,
        modifier = Modifier.weight(1f).semantics { contentDescription = label },
    )
    Text("${percent.roundToInt()}%", Modifier.width(44.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End)
}

/** Spotify 는 노트북과 데스크톱을 모두 Computer 로 알려준다. 모르는 종류는 스피커로 보인다. */
@DrawableRes
private fun deviceIcon(type: String?): Int = when (type?.lowercase()) {
    "smartphone" -> R.drawable.ic_device_phone
    "computer" -> R.drawable.ic_device_computer
    "tv", "stb", "castvideo" -> R.drawable.ic_device_tv
    "tablet" -> R.drawable.ic_device_tablet
    "automobile" -> R.drawable.ic_device_car
    "gameconsole" -> R.drawable.ic_device_game
    else -> R.drawable.ic_device
}

@Composable
private fun QueueSheet(model: AppViewModel) = SheetList(
    modifier = Modifier.fillMaxHeight(QUEUE_SHEET_HEIGHT),
    title = stringResource(R.string.up_next),
    emptyText = stringResource(R.string.up_next_empty),
    load = model::queue,
) { track ->
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Cover(track.thumbnail, 44.dp)
        Column {
            Text(titleWithReading(track.name), maxLines = 2, overflow = TextOverflow.Ellipsis)
            SecondaryText(artistsWithReading(track.artistNames))
        }
    }
}

@Composable
private fun <T> SheetList(
    title: String,
    emptyText: String,
    load: suspend () -> List<T>?,
    modifier: Modifier = Modifier,
    row: @Composable (T) -> Unit,
) {
    var isLoading by remember { mutableStateOf(true) }
    val loaded by produceState<List<T>?>(null) {
        value = load()
        isLoading = false
    }
    LazyColumn(modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        item {
            Text(
                title,
                Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        items(loaded.orEmpty()) { row(it) }
        if (loaded.isNullOrEmpty()) {
            item {
                Text(
                    if (isLoading) stringResource(R.string.loading) else emptyText,
                    Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
