package app.otolune.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import app.otolune.ui.Night

/** 이만큼 작게 줄이면 표지의 모양은 사라지고 색만 남는다. */
private const val SMALLEST_PX = 5
private const val SHOWN_PX = 160

/** 흰 글자가 읽히도록 덮는 어두움. */
private const val DIM = 0.6f

/**
 * 위젯 바탕에 까는, 아주 세게 흐린 표지.
 * 위젯은 뒤의 배경 화면을 흐리게 할 방법이 없어서 비치지 않게 막고 이 그림으로 유리 느낌을 낸다.
 */
fun hazeOf(cover: Bitmap): Bitmap {
    val readable = if (cover.config == Bitmap.Config.HARDWARE) cover.copy(Bitmap.Config.ARGB_8888, false) else cover
    // 한 번에 줄이거나 늘리면 네모난 자국이 남아 두 배씩 바꾼다.
    val shrunk = generateSequence(readable) { it.scale(maxOf(it.width / 2, SMALLEST_PX), maxOf(it.height / 2, SMALLEST_PX)) }
        .first { it.width <= SMALLEST_PX && it.height <= SMALLEST_PX }
    val blurred = generateSequence(shrunk) { it.scale(it.width * 2, it.height * 2) }.first { it.width >= SHOWN_PX }
    val haze = blurred.copy(Bitmap.Config.ARGB_8888, true)
    Canvas(haze).drawColor(ColorUtils.setAlphaComponent(Night.INK, (DIM * 255).toInt()))
    return haze
}
