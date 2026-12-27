package app.otolune.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.playback.NowPlaying
import app.otolune.reading.JapaneseReader
import app.otolune.spotify.Album
import app.otolune.spotify.Artist
import app.otolune.spotify.Image
import app.otolune.spotify.Track
import kotlinx.coroutines.launch

private const val TRACK_URI = "spotify:track:"
private const val TRACK_URL = "https://open.spotify.com/track/"

/** 곡 주소를 모르면 null. 앨범과 가수의 id 는 메뉴를 열 때 받는다. */
fun NowPlaying.asTrack(): Track? = uri?.takeIf { it.startsWith(TRACK_URI) }?.let {
    Track(
        uri = it,
        name = title,
        durationMs = durationMs,
        artists = listOf(Artist(artist)),
        album = Album(name = album, images = artUrl?.let { url -> listOf(Image(url)) }),
    )
}

/** 곡 메뉴와, 메뉴에서 이어지는 창들. 어느 화면에서 열어도 같다. */
@Composable
fun TrackMenus(model: AppViewModel, onLogin: () -> Unit) {
    var editing by remember { mutableStateOf<String?>(null) }
    model.menu?.let { menu ->
        GlassSheet(onDismiss = { model.menu = null }) {
            TrackMenuContent(model, menu, onEdit = { editing = it }) { model.menu = null }
        }
    }
    model.karaokeTarget?.let { target -> GlassSheet(onDismiss = { model.karaokeTarget = null }) { KaraokeSheet(model, target) } }
    model.wordsTitle?.let { title -> GlassSheet(onDismiss = { model.wordsTitle = null }) { WordsSheet(title) } }
    model.adding?.let { add ->
        GlassSheet(onDismiss = { model.adding = null }) { PlaylistPicker(model, add) { model.adding = null } }
    }
    model.repeating?.let { RepeatDialog(model, it) }
    model.naming?.let { NamePlaylistDialog(onDismiss = { model.naming = null }) { name -> model.createPlaylist(name, it.add) } }
    editing?.let { title -> EditReadingDialog(title) { editing = null } }
    model.removal?.let { pending ->
        GlassDialog(
            title = pending.tracks.singleOrNull()?.let { stringResource(R.string.remove_song, it.name) }
                ?: stringResource(R.string.remove_songs, pending.copies),
            confirm = stringResource(R.string.remove_all),
            onConfirm = pending.remove,
            onDismiss = { model.removal = null },
        ) {
            val description = if (pending.tracks.size == 1) R.string.remove_all_description else R.string.remove_songs_description
            Text(stringResource(description, pending.copies))
        }
    }
    if (model.needsReconnect) {
        GlassDialog(
            title = stringResource(R.string.reconnect_title),
            confirm = stringResource(R.string.reconnect),
            onConfirm = onLogin,
            onDismiss = { model.needsReconnect = false },
        ) { Text(stringResource(R.string.reconnect_description)) }
    }
}

@Composable
private fun TrackMenuContent(model: AppViewModel, menu: TrackMenu, onEdit: (String) -> Unit, onDone: () -> Unit) = Column(
    Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
) {
    var track by remember(menu) { mutableStateOf(menu.track) }
    LaunchedEffect(menu) {
        model.refreshLibraryIndex()
        track = model.fullTrack(menu.track)
    }
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val reading = rememberReading(track.name)
    val karaokeBrands by model.karaoke.brands.collectAsState()

    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Cover(track.thumbnail, 52.dp)
        Column(Modifier.weight(1f)) {
            Text(titleWithReading(track.name), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SecondaryText(artistsWithReading(track.artistNames))
        }
    }
    @Composable
    fun Entry(@DrawableRes icon: Int, label: String, detail: AnnotatedString? = null, action: () -> Unit) =
        MenuRow(icon, label, detail) { onDone(); action() }

    Entry(R.drawable.ic_queue_add, stringResource(R.string.add_to_queue)) { model.addToQueue(track) }
    Entry(R.drawable.ic_add, stringResource(R.string.add_to_playlist), placesOf(model, track)) { model.choosePlaylistFor(PendingAdd(listOf(track))) }
    if (karaokeBrands.isNotEmpty()) {
        Entry(R.drawable.ic_mic, stringResource(R.string.karaoke_title)) { model.karaokeTarget = KaraokeTarget(track.name, track.artistNames) }
    }
    menu.source?.let { source ->
        Entry(R.drawable.ic_remove, stringResource(R.string.remove_from_playlist)) { model.removeFromPlaylist(source, listOf(track)) }
    }
    menu.list?.let { list ->
        Entry(R.drawable.ic_select, stringResource(R.string.select_songs)) { model.selection = Selection(list, menu.source, setOf(menu.track.uri)) }
    }
    track.album?.takeIf { it.id != null }?.let { album ->
        Entry(R.drawable.ic_album, stringResource(R.string.go_to_album), titleWithReading(album.name)) { model.openAlbum(album) }
    }
    track.artists.filter { it.id != null }.forEach { artist ->
        Entry(R.drawable.ic_person, stringResource(R.string.go_to_artist), titleWithReading(artist.name)) { model.openArtist(artist) }
    }
    if (JapaneseReader.hasJapanese(track.name)) {
        if (reading != null) Entry(R.drawable.ic_words, stringResource(R.string.words_title)) { model.wordsTitle = track.name }
        Entry(R.drawable.ic_edit, stringResource(R.string.edit_reading)) { onEdit(track.name) }
        Entry(R.drawable.ic_copy, stringResource(R.string.copy_title)) {
            val text = if (reading == null) track.name else "${track.name} ($reading)"
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(track.name, text))) }
        }
    }
    Entry(R.drawable.ic_share, stringResource(R.string.share)) { share(context, track) }
}

/** 곡이 담긴 내 플레이리스트. 다 읽지 못했으면 없다고 하지 않는다. */
@Composable
private fun placesOf(model: AppViewModel, track: Track): AnnotatedString? {
    val members by model.libraryIndex.members.collectAsState()
    val loaded by model.libraryIndex.loaded.collectAsState()
    val playlists = model.editablePlaylists
    val names = remember(members, track, playlists) {
        playlists.filter { members[it.id].orEmpty().any(track::isSameSong) }.joinToString { it.name }
    }
    return when {
        names.isNotEmpty() -> AnnotatedString(stringResource(R.string.playlists_with_song, names))
        model.isIndexing && playlists.any { it.id !in loaded } -> AnnotatedString(stringResource(R.string.playlists_checking))
        !model.playlists.hasMore && playlists.isNotEmpty() && playlists.all { it.id in loaded } -> AnnotatedString(stringResource(R.string.playlists_without_song))
        else -> null
    }
}

@Composable
private fun RepeatDialog(model: AppViewModel, pending: PendingRepeat) {
    val add = pending.add
    val known = add.tracks.size - pending.fresh.size
    val isMove = add.from != null
    val name = pending.playlist.name
    GlassDialog(
        title = if (add.tracks.size == 1) stringResource(R.string.repeat_title) else stringResource(R.string.repeat_title_many, known),
        confirm = stringResource(
            when {
                isMove -> R.string.repeat_move
                pending.fresh.isEmpty() -> R.string.repeat_add
                else -> R.string.repeat_add_new
            },
        ),
        onConfirm = { model.confirmAdd(pending.playlist, add, if (isMove || pending.fresh.isNotEmpty()) pending.fresh else add.tracks) },
        onDismiss = { model.repeating = null },
    ) {
        Text(
            when {
                isMove -> stringResource(R.string.repeat_move_description, name, pending.fresh.size)
                pending.fresh.isEmpty() -> stringResource(R.string.repeat_add_description, name)
                else -> stringResource(R.string.repeat_add_new_description, name, pending.fresh.size)
            },
        )
    }
}

private fun share(context: Context, track: Track) {
    val text = "${track.name} – ${track.artistNames}\n$TRACK_URL${track.uri.removePrefix(TRACK_URI)}"
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(intent, null))
}

@Composable
private fun MenuRow(@DrawableRes icon: Int, label: String, detail: AnnotatedString? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().pressable(pressedScale = 0.98f, onClick = onClick).padding(horizontal = 24.dp, vertical = 13.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(18.dp),
) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
    Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (detail != null) SecondaryText(detail)
    }
}

@Composable
private fun PlaylistPicker(model: AppViewModel, add: PendingAdd, onDone: () -> Unit) {
    val playlists = model.playlists
    val members by model.libraryIndex.members.collectAsState()
    val choices = model.editablePlaylists.filter { it.id != add.from?.playlist?.id }
    // 보관함을 연 적이 없으면 첫 쪽만 있다.
    LaunchedEffect(playlists.items.size, playlists.isLoading) { if (playlists.error == null) playlists.loadMore() }
    LazyColumn(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        item {
            Text(
                stringResource(if (add.from == null) R.string.add_to_playlist else R.string.move_to_playlist),
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        item {
            MenuRow(R.drawable.ic_add, stringResource(R.string.playlist_new)) {
                onDone()
                model.nameNewPlaylist(add)
            }
        }
        items(choices, key = { it.id }) { playlist ->
            val inside = members[playlist.id].orEmpty()
            val known = remember(inside, add) { add.tracks.count { track -> inside.any(track::isSameSong) } }
            Row(
                Modifier.fillMaxWidth().pressable(pressedScale = 0.98f) { onDone(); model.addToPlaylist(playlist, add) }
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Cover(playlist.cover, 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(titleWithReading(playlist.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val note = when {
                        known == 0 -> null
                        add.tracks.size == 1 -> stringResource(R.string.already_added)
                        else -> stringResource(R.string.already_added_count, known)
                    }
                    SecondaryText(listOfNotNull(countText(playlist.trackCount), note).joinToString(" · "))
                }
                if (known > 0) Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        if (choices.isEmpty()) item { ListFooter(playlists, stringResource(R.string.playlist_none_editable)) }
    }
}

@Composable
private fun NamePlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    GlassDialog(
        title = stringResource(R.string.playlist_new),
        confirm = stringResource(R.string.playlist_create),
        canConfirm = name.isNotBlank(),
        onConfirm = { onCreate(name.trim()) },
        onDismiss = onDismiss,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.playlist_name)) }, singleLine = true)
    }
}

@Composable
private fun GlassDialog(
    title: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    canConfirm: Boolean = true,
    content: @Composable () -> Unit,
) = AlertDialog(
    modifier = Modifier.glass(LocalScreen.current, AlertDialogDefaults.shape, GlassTone.PANEL),
    containerColor = Color.Transparent,
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = content,
    confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }, enabled = canConfirm) { Text(confirm) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)
