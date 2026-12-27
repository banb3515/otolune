package app.otolune

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.otolune.playback.NowPlaying
import app.otolune.playback.Source
import app.otolune.ui.OtoluneTheme
import app.otolune.ui.TrackCover
import app.otolune.ui.rememberTrackCover
import kotlinx.coroutines.delay

/** 실제 음악을 건드리지 않고, Spotify 앱이 곡을 바꿀 때 보내는 순서대로 표지를 바꿔 본다. */
class CoverFadeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OtoluneTheme {
                var track by remember { mutableStateOf(track(0, cover(0))) }
                LaunchedEffect(Unit) {
                    for (index in 1..STEPS) {
                        delay(1_200)
                        track = track(index, null)
                        delay(60)
                        track = track(index, cover(index))
                        delay(200)
                        track = track(index, cover(index))
                    }
                }
                Box(Modifier.fillMaxSize(), Alignment.Center) { TrackCover(rememberTrackCover(track), 300.dp, 12.dp) }
            }
        }
    }

    private fun track(index: Int, art: Bitmap?) =
        NowPlaying(Source.PHONE, title = "시험 $index", artist = "", isPlaying = true, art = art)

    private fun cover(index: Int): Bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).also {
        Canvas(it).apply {
            drawColor(COLORS[index % COLORS.size])
            drawCircle(320f, 320f, 120f, Paint().apply { color = Color.WHITE })
        }
    }

    private companion object {
        const val STEPS = 6
        val COLORS = listOf(0xFFE8A0A0.toInt(), 0xFFA0E8A0.toInt(), 0xFFA0A0E8.toInt())
    }
}
