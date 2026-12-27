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

/** 곡을 길게 눌러 여는 메뉴. source 는 그 곡이 들어 있는, 고칠 수 있는 플레이리스트고, list 는 여러 곡을 고를 수 있는 목록이다. */
data class TrackMenu(val track: Track, val source: Detail.Collection? = null, val list: PagedList<Track>? = null)

/** 플레이리스트에 넣을 곡. from 이 있으면 넣은 뒤 그곳에서 뺀다. */
data class PendingAdd(val tracks: List<Track>, val from: Detail.Collection? = null)

/** 고른 플레이리스트에 이미 있는 곡이 있어 묻는 중이다. fresh 는 아직 없는 곡이다. */
class PendingRepeat(val playlist: Playlist, val add: PendingAdd, val fresh: List<Track>)

/** add 가 있으면 만들자마자 그 곡을 넣는다. */
data class NewPlaylist(val add: PendingAdd?)

/** 여러 곡을 빼거나 같은 곡이 여러 번 들어 있어, 모두 빼도 되는지 묻는 중이다. */
class PendingRemoval(val tracks: List<Track>, val copies: Int, val remove: () -> Unit)

/** 목록 하나에서 여러 곡을 고르는 중이다. */
data class Selection(val list: PagedList<Track>, val source: Detail.Collection?, val uris: Set<String>) {
    /** 고른 순서가 아니라 목록에 놓인 순서다. */
    val tracks: List<Track> get() = list.items.filter { it.uri in uris }.distinctBy { it.uri }

    fun toggle(track: Track) = copy(uris = if (track.uri in uris) uris - track.uri else uris + track.uri)
}
