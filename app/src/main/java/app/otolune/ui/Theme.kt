package app.otolune.ui

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlin.math.abs

/** 밤하늘 바탕과 달빛 강조색. 위젯도 같은 색을 쓴다. */
object Night {
    const val INK = 0xFF101118.toInt()
    val Moon = Color(0xFFF3DC94)
    val Text = Color(0xFFF5F4F8)
    val Muted = Color(0xFFABACBA)

    /** 어떤 표지든 흰 글자가 읽히도록 어두운 바탕색에 이만큼만 섞는다. */
    private const val TINT_RATIO = 0.42f
    private const val MIN_HUE_GAP = 25f
    private const val HUE_SHIFT = 38f

    fun tintOf(cover: Bitmap): Int = tintOf(Palette.from(cover).generate())

    /** 배경과 유리에 번지는 두 가지 색. 표지에 색이 하나뿐이면 색상환에서 조금 옮긴 색을 짝으로 쓴다. */
    fun glowOf(cover: Bitmap): Pair<Int, Int> {
        val palette = Palette.from(cover).generate()
        val first = tintOf(palette)
        val main = palette.vibrantSwatch ?: palette.dominantSwatch
        val other = listOfNotNull(palette.lightVibrantSwatch, palette.darkVibrantSwatch, palette.mutedSwatch, palette.darkMutedSwatch)
            .firstOrNull { main != null && hueGap(it.hsl[0], main.hsl[0]) > MIN_HUE_GAP }
        val second = other?.let { ColorUtils.blendARGB(INK, it.rgb, TINT_RATIO) } ?: shiftHue(first)
        return first to second
    }

    private fun hueGap(a: Float, b: Float): Float = abs(a - b).let { minOf(it, 360f - it) }

    private fun shiftHue(color: Int): Int {
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(color, it) }
        return ColorUtils.HSLToColor(floatArrayOf((hsl[0] + HUE_SHIFT) % 360f, hsl[1], hsl[2]))
    }

    private fun tintOf(palette: Palette): Int {
        val swatch = palette.vibrantSwatch ?: palette.darkVibrantSwatch ?: palette.mutedSwatch ?: palette.dominantSwatch
        return swatch?.let { ColorUtils.blendARGB(INK, it.rgb, TINT_RATIO) } ?: INK
    }
}

private val Colors = darkColorScheme(
    primary = Night.Moon,
    onPrimary = Color(0xFF2B2305),
    secondaryContainer = Color(0xFF34343F),
    onSecondaryContainer = Night.Text,
    background = Color(Night.INK),
    onBackground = Night.Text,
    surface = Color(Night.INK),
    onSurface = Night.Text,
    surfaceVariant = Color(0xFF262731),
    onSurfaceVariant = Night.Muted,
    surfaceContainerLow = Color(0xFF17181F),
    surfaceContainer = Color(0xFF17181F),
    surfaceContainerHigh = Color(0xFF20212A),
    surfaceContainerHighest = Color(0xFF292A34),
    outline = Color(0xFF7B7C8A),
    outlineVariant = Color(0xFF383945),
)

private val Type = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    )
}

@Composable
fun OtoluneTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
