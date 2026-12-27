package app.otolune.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val BLUR = 28.dp
private val INK = Color(Night.INK)

/** 유리 위쪽 모서리가 빛을 받은 것처럼 보이는 테두리. */
private val RIM = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.05f)))
private val FROST = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.05f)))

/** 지금 곡의 표지에서 번져 나오는 두 가지 색. 색이 바뀌는 동안 그리기만 다시 하도록 State 로 둔다. */
@Stable
class Glow(first: State<Color>, second: State<Color>) {
    val first by first
    val second by second
}

val LocalGlow = staticCompositionLocalOf { Glow(mutableStateOf(INK), mutableStateOf(INK)) }

@Composable
fun rememberGlow(cover: ImageBitmap?): Glow {
    val target by produceState(INK to INK, cover) {
        // 곡이 바뀌어 새 표지를 기다리는 동안에는 있던 색을 지킨다.
        if (cover != null) {
            value = withContext(Dispatchers.Default) {
                Night.glowOf(cover.asAndroidBitmap().readable()).let { Color(it.first) to Color(it.second) }
            }
        }
    }
    val first = animateColorAsState(target.first, tween(700), label = "glow")
    val second = animateColorAsState(target.second, tween(700), label = "glow")
    return remember { Glow(first, second) }
}

/** 그래픽 메모리에 있는 표지는 색을 읽을 수 없어 복사한다. */
private fun Bitmap.readable(): Bitmap = if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this

/** 어두운 바탕의 두 모서리에서 표지 색이 번진다. */
fun Modifier.ambient(glow: Glow, strength: Float): Modifier = drawBehind {
    drawRect(INK)
    glowSpot(glow.first, Offset(size.width * 0.1f, 0f), size.maxDimension * 0.62f, strength)
    glowSpot(glow.second, Offset(size.width, size.height * 0.72f), size.maxDimension * 0.55f, strength * 0.8f)
}

private fun DrawScope.glowSpot(color: Color, center: Offset, radius: Float, strength: Float) =
    drawRect(Brush.radialGradient(listOf(color.copy(alpha = strength), color.copy(alpha = 0f)), center, radius))

/** 유리 뒤에 비칠 화면. */
class Backdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

/** 앱 화면 전체. 그 위에 뜨는 아래 창·메뉴·대화 상자의 유리에 비친다. */
val LocalScreen = staticCompositionLocalOf<Backdrop> { error("Backdrop 이 없습니다") }

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/** 이 화면을 그리면서 유리가 쓸 수 있게 담아 둔다. */
fun Modifier.recordTo(backdrop: Backdrop): Modifier = onGloballyPositioned { backdrop.origin = it.positionOnScreen() }.drawWithContent {
    backdrop.layer.record { this@drawWithContent.drawContent() }
    drawLayer(backdrop.layer)
}

/** 유리의 짙기. ink 는 뒤를 누르는 정도, tint 는 표지 색이 도는 정도, sheen 은 위쪽의 밝은 빛이다. */
enum class GlassTone(val ink: Float, val tint: Float, val sheen: Float) {
    BAR(ink = 0.5f, tint = 1f, sheen = 0.08f),

    /** 글이 많은 창·메뉴. 어둡게 눌러 글자가 또렷하다. */
    PANEL(ink = 0.8f, tint = 0.3f, sheen = 0.03f),
}

/** 뒤가 흐리게 비치는 유리. backdrop 에 담긴 화면 바깥에 떠 있는 것에만 쓴다. */
@Composable
fun Modifier.glass(backdrop: Backdrop, shape: Shape, tone: GlassTone = GlassTone.BAR): Modifier {
    val glow = LocalGlow.current
    val blurred = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    // 아래 창·메뉴는 다른 윈도우에 그려져 화면 좌표로 맞춘다.
    return onGloballyPositioned { origin = it.positionOnScreen() }.clip(shape).drawBehind {
        val shift = backdrop.origin - origin
        blurred.renderEffect = BlurEffect(BLUR.toPx(), BLUR.toPx(), TileMode.Clamp)
        blurred.record { translate(shift.x, shift.y) { drawLayer(backdrop.layer) } }
        drawLayer(blurred)
        // 밝은 표지가 뒤로 지나가도 글자가 읽히도록 먼저 어둡게 누른다.
        drawRect(INK.copy(alpha = tone.ink))
        drawRect(
            Brush.linearGradient(
                listOf(glow.first.copy(alpha = 0.72f * tone.tint), glow.second.copy(alpha = 0.42f * tone.tint)),
                Offset.Zero,
                Offset(size.width, size.height),
            ),
        )
        // 끝을 정해 주지 않으면 중간에서 빛이 끊겨 가로줄이 보인다.
        drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = tone.sheen), Color.White.copy(alpha = 0f)), endY = size.height / 2))
    }.border(1.dp, RIM, shape)
}

/** 목록 안의 카드. 뒤를 흐리게 하지 않아 많이 놓아도 가볍다. */
fun Modifier.frost(shape: Shape): Modifier = background(FROST, shape).border(1.dp, RIM, shape)
