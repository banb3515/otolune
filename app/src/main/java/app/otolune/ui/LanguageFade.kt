package app.otolune.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val FADE_MS = 420

/** 고른 언어가 지금 화면과 같으면 바뀌었다는 소식이 오지 않으므로 이만큼만 기다린다. */
private const val CHANGE_TIMEOUT_MS = 800L

/** 언어를 바꾸는 동안 이전 화면을 사진으로 덮어 두었다가, 새 언어로 다시 그려지면 서서히 걷어 낸다. */
class LanguageFade(private val screen: Backdrop) {
    var before by mutableStateOf<ImageBitmap?>(null)

    suspend fun change(apply: () -> Unit) {
        before = screen.layer.toImageBitmap()
        apply()
    }
}

val LocalLanguageFade = staticCompositionLocalOf<LanguageFade> { error("LanguageFade 가 없습니다") }

@Composable
fun LanguageFadeOverlay(fade: LanguageFade) {
    val image = fade.before ?: return
    val alpha = remember(image) { Animatable(1f) }
    val configuration by rememberUpdatedState(LocalConfiguration.current)
    val shown = remember(image) { configuration.locales }
    LaunchedEffect(image) {
        withTimeoutOrNull(CHANGE_TIMEOUT_MS) { snapshotFlow { configuration.locales }.first { it != shown } }
        alpha.animateTo(0f, tween(FADE_MS))
        fade.before = null
    }
    Image(
        image,
        contentDescription = null,
        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
        contentScale = ContentScale.FillBounds,
    )
}
