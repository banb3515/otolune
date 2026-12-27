package app.otolune.ui

import app.otolune.playback.NowPlaying
import app.otolune.spotify.Track

/** 밀 때 옆에서 따라 들어오는 곡. art 는 작은 표지, cover 는 큰 표지이고 주소나 비트맵이다. */
data class Neighbor(val title: String, val artist: String, val art: Any?, val cover: Any? = art)

fun Track.asNeighbor() = Neighbor(name, artistNames, thumbnail, cover)

fun NowPlaying.asNeighbor() = Neighbor(title, artist, artUrl ?: art)

/** 앱을 켠 뒤 지나온 곡들. 이전 곡으로 돌아가면 한 칸 되감는다. */
data class PlayHistory(val past: List<Neighbor> = emptyList(), val current: Neighbor? = null) {
    fun moveTo(next: Neighbor): PlayHistory = when {
        current == null -> copy(current = next)
        current.isSameSong(next) -> copy(current = next)
        past.lastOrNull()?.isSameSong(next) == true -> PlayHistory(past.dropLast(1), next)
        else -> PlayHistory((past + current).takeLast(LIMIT), next)
    }

    private fun Neighbor.isSameSong(other: Neighbor) = title == other.title && artist == other.artist

    private companion object {
        const val LIMIT = 30
    }
}
