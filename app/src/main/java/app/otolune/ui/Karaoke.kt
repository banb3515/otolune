package app.otolune.ui

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.karaoke.KaraokeBook
import app.otolune.karaoke.KaraokeBrand
import app.otolune.karaoke.KaraokeMatch
import app.otolune.karaoke.KaraokeSong
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 노래방 번호 줄의 높이. 번호가 늦게 와도 재생 화면이 움직이지 않는다. */
val KARAOKE_LINE_HEIGHT = 34.dp

/** 곡을 빠르게 넘기는 동안에는 묻지 않는다. */
private const val SKIP_MS = 600L

/** 번호를 볼 곡. 휴대폰 세션이 곡 주소를 주지 않아도 찾을 수 있게 이름만 쓴다. */
data class KaraokeTarget(val title: String, val artist: String)

private class KaraokeLookup(
    val matches: Map<KaraokeBrand, KaraokeMatch>,
    val isLoading: Boolean,
    val retry: () -> Unit,
)

@Composable
private fun rememberKaraoke(book: KaraokeBook, target: KaraokeTarget, waitMs: Long = 0): KaraokeLookup {
    val brands by book.brands.collectAsState()
    val revision by book.revision.collectAsState()
    var attempt by remember { mutableIntStateOf(0) }
    var matches by remember(target, brands, revision) { mutableStateOf(book.saved(target.title, target.artist)) }
    var isLoading by remember(target, brands, revision, attempt) { mutableStateOf(!book.isFresh(target.title, target.artist)) }
    LaunchedEffect(target, brands, revision, attempt) {
        if (!isLoading) return@LaunchedEffect
        delay(waitMs)
        matches = book.find(target.title, target.artist)
        isLoading = false
    }
    return KaraokeLookup(matches, isLoading) { attempt++ }
}

@Composable
private fun rememberCopy(): (KaraokeBrand, String) -> Unit {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    return { brand, number -> scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(brand.label, number))) } }
}

/** 재생 화면의 「TJ 52924 · KY 57798」. 번호를 누르면 복사하고, 확실하지 않으면 고르는 창을 연다. */
@Composable
fun KaraokeLine(model: AppViewModel, target: KaraokeTarget) {
    val brands by model.karaoke.brands.collectAsState()
    if (brands.isEmpty()) return
    val lookup = rememberKaraoke(model.karaoke, target, SKIP_MS)
    val copy = rememberCopy()
    Row(Modifier.fillMaxWidth().height(KARAOKE_LINE_HEIGHT), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        KaraokeBrand.entries.filter { it in brands }.forEach { brand ->
            val match = lookup.matches[brand]
            val number = match?.song?.number
            when {
                number != null -> KaraokeChip(brand, number, stringResource(R.string.copy), isKnown = true) { copy(brand, number) }
                lookup.isLoading -> KaraokeChip(brand, "…")
                match == null -> KaraokeChip(brand, stringResource(R.string.karaoke_failed), stringResource(R.string.karaoke_retry), onClick = lookup.retry)
                match.candidates.isEmpty() -> KaraokeChip(brand, stringResource(R.string.karaoke_none))
                else -> KaraokeChip(brand, stringResource(R.string.karaoke_candidates, match.candidates.size), stringResource(R.string.karaoke_choose)) {
                    model.karaokeTarget = target
                }
            }
        }
    }
}

@Composable
private fun KaraokeChip(brand: KaraokeBrand, value: String, clickLabel: String? = null, isKnown: Boolean = false, onClick: (() -> Unit)? = null) = Row(
    (if (onClick == null) Modifier else Modifier.pressable(CircleShape, onClickLabel = clickLabel, onClick = onClick)).padding(vertical = 5.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val color = MaterialTheme.colorScheme.onSurface
    Text(brand.label, style = MaterialTheme.typography.labelMedium, color = color.copy(alpha = 0.6f))
    Text(
        value,
        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
        color = color.copy(alpha = if (isKnown) 1f else 0.6f),
        fontWeight = if (isKnown) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
    )
}

/** 곡 메뉴에서 여는 창. 번호를 크게 보여 주고, 다른 곡이 나왔으면 바로 고를 수 있다. */
@Composable
fun KaraokeSheet(model: AppViewModel, target: KaraokeTarget) = Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
    val brands by model.karaoke.brands.collectAsState()
    val lookup = rememberKaraoke(model.karaoke, target)
    val copy = rememberCopy()
    Column(Modifier.padding(horizontal = 24.dp)) {
        Text(titleWithReading(target.title), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        SecondaryText(artistsWithReading(target.artist))
    }
    KaraokeBrand.entries.filter { it in brands }.forEach { brand ->
        val match = lookup.matches[brand]
        BrandNumber(brand, match, lookup.isLoading, onCopy = { copy(brand, it) }, onRetry = lookup.retry)
        match?.candidates.orEmpty().filter { it != match?.song }.forEach { song ->
            CandidateRow(song) { model.karaoke.pick(brand, target.title, target.artist, song) }
        }
    }
}

@Composable
private fun BrandNumber(brand: KaraokeBrand, match: KaraokeMatch?, isLoading: Boolean, onCopy: (String) -> Unit, onRetry: () -> Unit) {
    val song = match?.song
    val (click, label) = when {
        song != null -> ({ onCopy(song.number) }) to stringResource(R.string.copy)
        match == null && !isLoading -> onRetry to stringResource(R.string.karaoke_retry)
        else -> null to null
    }
    Column(
        Modifier.fillMaxWidth().then(if (click == null) Modifier else Modifier.pressable(pressedScale = 0.98f, onClickLabel = label, onClick = click))
            .padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 6.dp),
    ) {
        Text(brand.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when {
            song != null -> {
                Text(song.number, style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.SemiBold)
                SecondaryText("${song.title} · ${song.singer}")
            }
            isLoading -> Text(stringResource(R.string.loading))
            match == null -> Text(stringResource(R.string.karaoke_failed_hint))
            match.candidates.isEmpty() -> Text(stringResource(R.string.karaoke_none))
            else -> Text(stringResource(R.string.karaoke_choose_hint))
        }
    }
}

@Composable
private fun CandidateRow(song: KaraokeSong, onPick: () -> Unit) = Row(
    Modifier.fillMaxWidth().pressable(pressedScale = 0.98f, onClickLabel = stringResource(R.string.karaoke_choose), onClick = onPick)
        .padding(horizontal = 24.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        SecondaryText(song.singer)
    }
    Text(song.number, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
}
