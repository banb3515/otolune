package app.otolune.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.otolune.spotify.Album
import app.otolune.spotify.Artist
import app.otolune.spotify.Playlist
import app.otolune.spotify.Track

/** 탭 위에 겹쳐 여는 화면. */
sealed interface Detail {
    val key: String

    data object Settings : Detail {
        override val key = "settings"
    }

    /** playlist 가 null 이면 좋아요 표시한 곡이다. */
    data class Collection(val playlist: Playlist?, val tracks: PagedList<Track>) : Detail {
        override val key = "collection-${playlist?.id}"
    }

    data class AlbumPage(val album: Album, val tracks: PagedList<Track>) : Detail {
        override val key = "album-${album.id}"
    }

    class ArtistPage(artist: Artist, val albums: PagedList<Album>) : Detail {
        /** 처음에는 이름만 있고, 사진은 늦게 온다. */
        var artist by mutableStateOf(artist)
        override val key = "artist-${artist.id}"
    }

    class PlaylistEdit(val playlist: Playlist, val editor: PlaylistEditor) : Detail {
        override val key = "edit-${playlist.id}"
    }
}

/** 곡을 길게 눌러 여는 메뉴. source 는 그 곡이 들어 있는, 고칠 수 있는 플레이리스트다. */
data class TrackMenu(val track: Track, val source: Detail.Collection? = null)

/** track 이 있으면 만들자마자 그 곡을 넣는다. */
data class NewPlaylist(val track: Track?)

/** 같은 곡이 여러 번 들어 있어, 모두 빼도 되는지 묻는 중이다. */
class PendingRemoval(val track: Track, val copies: Int, val remove: () -> Unit)
