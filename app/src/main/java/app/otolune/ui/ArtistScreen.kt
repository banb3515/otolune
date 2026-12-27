package app.otolune.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.release.canNotify
import app.otolune.spotify.Album
import app.otolune.spotify.Artist

private val PHOTO = 168.dp
private val CELL = 150.dp
private val ALBUM_SHAPE = RoundedCornerShape(12.dp)
private const val PREFETCH_ALBUMS = 4

@Composable
fun ArtistScreen(model: AppViewModel, page: Detail.ArtistPage) {
    val artist = page.artist
    val photo = artist.images?.firstOrNull()?.url
    val tint = rememberCoverTint(photo)
    val grid = rememberLazyGridState()
    val barStart = with(LocalDensity.current) { PHOTO.toPx() }
    val hasBar by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > barStart } }
    val albums = page.albums
    val isNearEnd by remember(albums) {
        derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= albums.items.size - PREFETCH_ALBUMS }
    }
    LaunchedEffect(isNearEnd, albums.items.size) { if (isNearEnd && albums.error == null) albums.loadMore() }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to tint, 0.55f to tint.copy(alpha = 0f)))) {
        LazyVerticalGrid(
            GridCells.Adaptive(CELL),
            Modifier.fillMaxSize().statusBarsPadding(),
            state = grid,
            contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, listPadding().calculateBottomPadding()),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(photo, PHOTO, corner = PHOTO / 2)
                    Text(
                        titleWithReading(artist.name),
                        Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp),
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        stringResource(R.string.albums),
                        Modifier.fillMaxWidth().padding(start = 8.dp, top = 26.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            items(albums.items) { album -> AlbumCard(album, Modifier.animateItem()) { model.openAlbum(album) } }
            item(span = { GridItemSpan(maxLineSpan) }) { ListFooter(albums, stringResource(R.string.albums_empty)) }
        }
        CollectionBar(artist.name, tint, hasBar, model::goBack) { ReleaseBell(model, artist) }
    }
}

/** 이 가수의 신곡 알림을 켜고 끈다. 알림 권한은 켤 때 묻는다. */
@Composable
private fun ReleaseBell(model: AppViewModel, artist: Artist) {
    val watched by model.releases.artists.collectAsState()
    val context = LocalContext.current
    val turnOn = { if (canNotify(context)) model.watchReleases(artist) else model.warnNotificationsBlocked() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { turnOn() }
    val id = artist.id ?: return
    if (watched.any { it.id == id }) {
        ActionIcon(R.drawable.ic_bell_on, stringResource(R.string.releases_turn_off), iconSize = 22.dp) { model.releases.unwatch(id) }
        return
    }
    ActionIcon(R.drawable.ic_bell, stringResource(R.string.releases_turn_on), iconSize = 22.dp) {
        val mustAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !canNotify(context)
        if (mustAsk) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else turnOn()
    }
}

@Composable
private fun AlbumCard(album: Album, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.pressable(ALBUM_SHAPE, pressedScale = 0.97f, onClick = onClick).padding(8.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
) {
    BoxWithConstraints { Cover(album.cover, maxWidth, corner = 10.dp) }
    Text(
        titleWithReading(album.name),
        Modifier.padding(top = 6.dp),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    val single = if (album.type == "single") stringResource(R.string.album_single) else null
    SecondaryText(listOfNotNull(album.year, single).joinToString(" · "))
}
