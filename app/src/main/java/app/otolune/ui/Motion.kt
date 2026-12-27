package app.otolune.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.toBitmap
import app.otolune.playback.NowPlaying
import app.otolune.playback.looksSame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// 움직임을 한곳에 모아 화면마다 같은 느낌이 나게 한다.
// 시스템에서 애니메이션을 끄면 Compose 가 알아서 바로 끝낸다.

private val EaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
private const val PAGE_MS = 320
private const val COVER_FADE_MS = 380
private const val COVER_PX = 720

/** 곡이 바뀔 때 표지가 늦게 오는 동안 이전 표지를 이만큼 붙잡아 둔다. */
private const val COVER_HOLD_MS = 1500L
private const val COVER_RETRY_MS = 5000L
private const val COVER_RETRIES = 3

/** 누르는 동안 살짝 작아졌다가 튕겨 돌아온다. */
@Composable
fun Modifier.pressScale(source: InteractionSource, pressedScale: Float = 0.86f): Modifier {
    val isPressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (isPressed) pressedScale else 1f,
        spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** 카드와 줄에 쓰는, 눌림 효과가 있는 누르기. */
@Composable
fun Modifier.pressable(
    shape: Shape = RectangleShape,
    pressedScale: Float = 0.96f,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return pressScale(source, pressedScale).clip(shape).combinedClickable(
        interactionSource = source,
        indication = LocalIndication.current,
        enabled = enabled,
        onClickLabel = onClickLabel,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        onClick = onClick,
    )
}

/** 안으로 들어가면 오른쪽에서, 돌아오면 왼쪽에서 밀려온다. 같은 깊이의 탭끼리는 제자리에서 바뀐다. */
fun pageTransition(from: Int, to: Int): ContentTransform {
    if (from == to) {
        return fadeIn(tween(PAGE_MS, easing = EaseOut)) + scaleIn(tween(PAGE_MS, easing = EaseOut), 0.97f) togetherWith
            fadeOut(tween(90))
    }
    val direction = if (to > from) 1 else -1
    return slideInHorizontally(tween(PAGE_MS, easing = EaseOut)) { direction * it / 4 } + fadeIn(tween(PAGE_MS)) togetherWith
        slideOutHorizontally(tween(PAGE_MS, easing = EaseOut)) { -direction * it / 8 } + fadeOut(tween(PAGE_MS / 2))
}

/** 아이콘이 바뀔 때(재생↔정지, 하트) 커지면서 나타난다. */
fun <T> AnimatedContentTransitionScope<T>.iconSwap(): ContentTransform =
    (fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium), 0.5f) togetherWith
        fadeOut(tween(90)) + scaleOut(tween(120), 0.5f)) using SizeTransform(clip = false)

/** 곡이 바뀔 때 제목이 옆으로 흘러 바뀐다. */
fun <T> AnimatedContentTransitionScope<T>.titleSwap(): ContentTransform =
    (slideInHorizontally(tween(PAGE_MS, easing = EaseOut)) { it / 6 } + fadeIn(tween(PAGE_MS)) togetherWith
        slideOutHorizontally(tween(PAGE_MS / 2)) { -it / 10 } + fadeOut(tween(PAGE_MS / 2))) using SizeTransform(clip = false)

/** 불러오는 자리가 천천히 밝아졌다 어두워진다. */
@Composable
fun rememberPulse(): State<Float> = rememberInfiniteTransition(label = "pulse").animateFloat(
    initialValue = 1f,
    targetValue = 0.45f,
    animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
    label = "pulse",
)

/** 다 받은 표지만 돌려준다. 새 표지를 받는 동안과 같은 표지가 다시 왔을 때는 지금 표지를 그대로 둔다. */
@Composable
fun rememberTrackCover(track: NowPlaying?): ImageBitmap? {
    val context = LocalContext.current
    // 휴대폰이 준 표지는 바로 쓸 수 있어 먼저 쓴다.
    val source: Any? = track?.art ?: track?.artUrl
    var shown by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(source) {
        val next = loadCover(context, source)
        if (next != null) {
            val current = shown
            val isSame = current != null && withContext(Dispatchers.Default) { next.looksSame(current) }
            if (!isSame) shown = next
            return@LaunchedEffect
        }
        delay(COVER_HOLD_MS)
        shown = null
        if (source !is String) return@LaunchedEffect
        repeat(COVER_RETRIES) {
            delay(COVER_RETRY_MS)
            shown = loadCover(context, source) ?: return@repeat
            return@LaunchedEffect
        }
    }
    return remember(shown) { shown?.asImageBitmap() }
}

private suspend fun loadCover(context: Context, source: Any?): Bitmap? = when (source) {
    null -> null
    is Bitmap -> source
    else -> {
        val request = ImageRequest.Builder(context).data(source).size(COVER_PX).build()
        SingletonImageLoader.get(context).execute(request).image?.toBitmap()
    }
}

/** 새 표지가 이전 표지 위로 나타난다. 다 나타날 때까지 이전 표지를 밑에 그대로 두어 바탕이 비치지 않는다. */
@Composable
fun TrackCover(cover: ImageBitmap?, size: Dp, corner: Dp, fades: Boolean = true) {
    var below by remember { mutableStateOf<ImageBitmap?>(null) }
    var above by remember { mutableStateOf(cover) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(cover) {
        if (cover === above) return@LaunchedEffect
        if (!fades) {
            above = cover
            below = null
            fade.snapTo(1f)
            return@LaunchedEffect
        }
        // 나타나던 중에 또 바뀌면 더 잘 보이던 쪽을 밑에 둔다.
        if (fade.value > 0.5f) below = above
        fade.snapTo(0f)
        above = cover
        fade.animateTo(1f, tween(COVER_FADE_MS))
        below = null
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        below?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.graphicsLayer { alpha = fade.value }) {
            above?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
                ?: Cover(null, size, corner = corner)
        }
    }
}
