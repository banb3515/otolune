package app.otolune

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.otolune.spotify.Artist
import app.otolune.spotify.Track
import app.otolune.ui.LocalPronunciation
import app.otolune.ui.OtoluneTheme
import app.otolune.ui.TrackRow

/** 음악을 틀지 않고, 길이가 다른 제목마다 막대가 어디부터 나오는지 본다. */
class MusicBarsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OtoluneTheme {
                CompositionLocalProvider(LocalPronunciation provides App.graph(this).pronunciation) {
                    Surface {
                        Column(Modifier.systemBarsPadding()) {
                            TITLES.forEachIndexed { index, title ->
                                TrackRow(track(title), isCurrent = true, isPlaying = index != TITLES.lastIndex, onClick = {}, onLongClick = {}) {
                                    Box(Modifier.size(48.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun track(title: String) = Track(uri = title, name = title, artists = listOf(Artist(name = "Mrs. GREEN APPLE")))

    private companion object {
        val TITLES = listOf("私", "うブ", "プロジェクト4", "どこかで日は昇る", "夏の夜のプレイリスト", "灰色と青 ( + 菅田将暉 ) とても長い題名の曲", "멈춘 곡")
    }
}
