package app.otolune.playback

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.scale
import kotlin.math.abs

private const val SAMPLE_PX = 32

/** 압축 때문에 생기는 색 오차(0~255)만 같은 그림으로 본다. 어두운 표지끼리 헷갈리지 않게 한 점의 차이도 본다. */
private const val MAX_MEAN_DIFFERENCE = 3
private const val MAX_POINT_DIFFERENCE = 48

/** 같은 표지인지 본다. Spotify 앱은 곡이 바뀔 때 같은 표지를 여러 번 새로 보낸다. */
fun Bitmap.looksSame(other: Bitmap): Boolean {
    if (this === other) return true
    val mine = samplePixels()
    val theirs = other.samplePixels()
    val differences = mine.indices.map { i ->
        maxOf(
            abs(Color.red(mine[i]) - Color.red(theirs[i])),
            abs(Color.green(mine[i]) - Color.green(theirs[i])),
            abs(Color.blue(mine[i]) - Color.blue(theirs[i])),
        )
    }
    return differences.average() < MAX_MEAN_DIFFERENCE && differences.max() < MAX_POINT_DIFFERENCE
}

private fun Bitmap.samplePixels(): IntArray {
    // 하드웨어 비트맵은 픽셀을 바로 읽을 수 없다.
    var image = if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this
    // 한 번에 줄이면 일부 픽셀만 뽑히므로 절반씩 줄여 평균을 낸다.
    while (image.width >= SAMPLE_PX * 4 && image.height >= SAMPLE_PX * 4) image = image.scale(image.width / 2, image.height / 2)
    val pixels = IntArray(SAMPLE_PX * SAMPLE_PX)
    image.scale(SAMPLE_PX, SAMPLE_PX).getPixels(pixels, 0, SAMPLE_PX, 0, 0, SAMPLE_PX, SAMPLE_PX)
    return pixels
}
