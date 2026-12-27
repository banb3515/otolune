package app.otolune.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.reading.PronunciationStore
import app.otolune.spotify.Track
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TINT_SAMPLE_PX = 96
private const val ARTIST_SEPARATOR = ", "

/** 링크의 기본 색은 발음 색과 같아서 글자색을 그대로 두고, 누르는 동안에만 밑줄을 긋는다. */
private val NAME_LINK = TextLinkStyles(
    style = SpanStyle(textDecoration = TextDecoration.None),
    pressedStyle = SpanStyle(textDecoration = TextDecoration.Underline),
)

val LocalPronunciation = staticCompositionLocalOf<PronunciationStore> { error("PronunciationStore 가 없습니다") }

/** 미니 플레이어와 탭 막대에 마지막 줄이 가려지지 않게 목록 끝에 두는 여백. */
val LocalBottomInset = staticCompositionLocalOf { 0.dp }

@Composable
fun listPadding() = PaddingValues(bottom = LocalBottomInset.current + 16.dp)

@Composable
fun rememberReading(title: String): String? {
    val store = LocalPronunciation.current
    val revision by store.revision.collectAsState()
    var reading by remember(title, revision) { mutableStateOf(store.cached(title)) }
    LaunchedEffect(title, revision) { reading = store.reading(title) }
    return reading
}

/** 「제목 (발음)」. Windows 확장과 같은 모양으로 제목 바로 옆에 붙인다. */
@Composable
fun titleWithReading(title: String): AnnotatedString {
    val reading = rememberReading(title)
    val accent = MaterialTheme.colorScheme.primary
    return remember(title, reading) {
        buildAnnotatedString {
            append(title)
            if (reading != null) {
                withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Normal)) { append(" ($reading)") }
            }
        }
    }
}

/** 쉼표로 이어진 가수 이름마다 발음을 붙인다. onClick 이 있으면 이름을 하나씩 누를 수 있다. */
@Composable
fun artistsWithReading(names: String, onClick: ((String) -> Unit)? = null): AnnotatedString {
    val readings = names.split(ARTIST_SEPARATOR).map { name -> key(name) { name to rememberReading(name) } }
    val accent = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
    val currentOnClick by rememberUpdatedState(onClick)
    val isClickable = onClick != null
    return remember(readings, isClickable) {
        buildAnnotatedString {
            readings.forEachIndexed { index, (name, reading) ->
                if (index > 0) append(ARTIST_SEPARATOR)
                val label = buildAnnotatedString {
                    append(name)
                    if (reading != null) withStyle(SpanStyle(color = accent)) { append(" ($reading)") }
                }
                if (isClickable) {
                    withLink(LinkAnnotation.Clickable(name, NAME_LINK) { currentOnClick?.invoke(name) }) { append(label) }
                } else {
                    append(label)
                }
            }
        }
    }
}

/** 표지에서 뽑은 어두운 색. 아직 모르면 바탕색이다. */
@Composable
fun rememberCoverTint(url: String?): Color {
    val context = LocalContext.current
    val tint by produceState(Color(Night.INK), url) {
        if (url == null) return@produceState
        value = withContext(Dispatchers.IO) {
            val request = ImageRequest.Builder(context).data(url).size(TINT_SAMPLE_PX).allowHardware(false).build()
            val cover = SingletonImageLoader.get(context).execute(request).image?.toBitmap()
            Color(cover?.let(Night::tintOf) ?: Night.INK)
        }
    }
    return tint
}

@Composable
fun Cover(model: Any?, size: Dp, modifier: Modifier = Modifier, corner: Dp = 6.dp) = Box(
    modifier.size(size).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceVariant),
    contentAlignment = Alignment.Center,
) {
    if (model == null) {
        Icon(
            painterResource(R.drawable.ic_list),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(size * 0.4f),
        )
    } else {
        val context = LocalContext.current
        // 이미 받아 둔 표지는 바로 보이고, 새로 받은 표지만 서서히 나타난다.
        val request = remember(model) { ImageRequest.Builder(context).data(model).crossfade(true).build() }
        AsyncImage(request, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(size))
    }
}

/** 「좋아요 표시한 곡」은 Spotify 에 표지가 없어 직접 그린다. */
@Composable
fun LikedCover(size: Dp, corner: Dp = 6.dp) = Box(
    Modifier.size(size).clip(RoundedCornerShape(corner))
        .background(Brush.linearGradient(listOf(Color(0xFF3B4C8C), Color(0xFFB9A56A)))),
    contentAlignment = Alignment.Center,
) {
    Icon(painterResource(R.drawable.ic_heart), null, Modifier.size(size * 0.42f), tint = Color.White)
}

@Composable
fun ActionIcon(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    iconSize: Dp = 24.dp,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val color by animateColorAsState(tint, label = "tint")
    IconButton(onClick = onClick, modifier = modifier.pressScale(source), interactionSource = source) {
        AnimatedContent(icon, transitionSpec = { iconSwap() }, label = "icon") { shown ->
            Icon(painterResource(shown), contentDescription = label, tint = color, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
fun SecondaryText(text: String, modifier: Modifier = Modifier, maxLines: Int = 1, onTextLayout: (TextLayoutResult) -> Unit = {}) =
    SecondaryText(AnnotatedString(text), modifier, maxLines, onTextLayout)

@Composable
fun SecondaryText(text: AnnotatedString, modifier: Modifier = Modifier, maxLines: Int = 1, onTextLayout: (TextLayoutResult) -> Unit = {}) = Text(
    text,
    modifier,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    onTextLayout = onTextLayout,
)

private val TextLayoutResult.textEnd: Float get() = (0 until lineCount).maxOf { getLineRight(it) }

@Composable
fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) = Row(
    modifier = modifier.fillMaxWidth()
        .pressable(
            pressedScale = 0.98f,
            enabled = !track.isLocal,
            onLongClick = onLongClick,
            onLongClickLabel = stringResource(R.string.more_options),
            onClick = onClick,
        )
        .padding(start = 20.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    val titleColor by animateColorAsState(
        if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        label = "current",
    )
    Cover(track.thumbnail, 50.dp)
    var titleEnd by remember { mutableFloatStateOf(0f) }
    var artistEnd by remember { mutableFloatStateOf(0f) }
    Column(
        Modifier.weight(1f).musicBars(isCurrent, isPlaying, maxOf(titleEnd, artistEnd)),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            titleWithReading(track.name),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
            color = titleColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { titleEnd = it.textEnd },
        )
        SecondaryText(
            if (track.isLocal) AnnotatedString(stringResource(R.string.local_file)) else artistsWithReading(track.artistNames),
            onTextLayout = { artistEnd = it.textEnd },
        )
    }
    trailing()
}

/** 첫 쪽을 불러오는 동안 줄 모양을 미리 보여 준다. */
@Composable
fun SkeletonRow(modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    val shape = RoundedCornerShape(6.dp)
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(Modifier.size(50.dp).clip(shape).background(color))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.width(180.dp).height(14.dp).clip(shape).background(color))
        Box(Modifier.width(110.dp).height(12.dp).clip(shape).background(color))
    }
}

@Composable
fun EditReadingDialog(title: String, onDismiss: () -> Unit) {
    val store = LocalPronunciation.current
    var text by remember(title) { mutableStateOf(store.known(title).orEmpty()) }
    AlertDialog(
        modifier = Modifier.glass(LocalScreen.current, AlertDialogDefaults.shape, GlassTone.PANEL),
        containerColor = Color.Transparent,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_reading)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.reading_label)) },
                    supportingText = { Text(stringResource(R.string.reading_hint)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { store.edit(title, text); onDismiss() }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 넓은 화면에서는 왼쪽 막대에 설정이 있다. */
@Composable
fun SettingsAction(model: AppViewModel) {
    if (!LocalIsWide.current) ActionIcon(R.drawable.ic_settings, stringResource(R.string.settings), onClick = model::openSettings)
}
