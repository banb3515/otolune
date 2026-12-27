package app.otolune.widget

import android.graphics.Bitmap
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.widget.RemoteViews
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.otolune.MainActivity
import app.otolune.R
import app.otolune.ui.Night

private val White = ColorProvider(Night.Text)
private val Muted = ColorProvider(Night.Text.copy(alpha = 0.7f))
private val Accent = ColorProvider(Night.Moon)
private val Ink = ColorProvider(Color(Night.INK))
private val Placeholder = ColorProvider(Color(0x33FFFFFF))

/** 이보다 좁으면 두 칸 너비로 본다. */
private val WIDE = 250.dp

/** 갤럭시 홈 화면의 한 칸 높이는 102dp, 두 칸은 234dp, 세 칸은 366dp 쯤이다. */
private val ONE_ROW = 90.dp
private val TWO_ROWS = 150.dp
private val THREE_ROWS = 300.dp

private val UP_NEXT_ROW = 46.dp

@Composable
private fun string(@StringRes id: Int): String = LocalContext.current.getString(id)

@Composable
fun WidgetContent(frame: WidgetFrame) {
    val state = frame.state
    val size = LocalSize.current
    val isWide = size.width >= WIDE
    Box(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp)
            .background(Color(state.tint)).clickable(actionStartActivity<MainActivity>()),
        contentAlignment = Alignment.Center,
    ) {
        frame.haze?.let {
            Image(
                ImageProvider(it),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxSize().cornerRadius(24.dp),
                contentScale = ContentScale.Crop,
            )
        }
        Image(
            ImageProvider(R.drawable.widget_glass),
            contentDescription = null,
            modifier = GlanceModifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds,
        )
        when {
            state.isEmpty -> Empty()
            size.height < ONE_ROW -> Strip(frame, isWide)
            size.height < TWO_ROWS -> if (isWide) Bar(frame, size) else Pill(frame, size)
            !isWide -> Square(frame, size)
            size.height < THREE_ROWS -> Card(frame, size)
            else -> Large(frame, size)
        }
    }
}

@Composable
private fun Empty() = Text(
    string(R.string.widget_empty),
    modifier = GlanceModifier.padding(12.dp),
    style = TextStyle(color = Muted, fontSize = 13.sp),
    maxLines = 3,
)

/** 한 칸보다 낮은 자리: 한 줄에 제목과 재생 버튼만. */
@Composable
private fun Strip(frame: WidgetFrame, isWide: Boolean) = Row(
    modifier = GlanceModifier.fillMaxSize().padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (isWide) TrackCover(frame, 44.dp)
    Titles(frame, GlanceModifier.defaultWeight().padding(horizontal = 8.dp), titleSize = 14.sp, showArtist = false)
    PlayButton(frame.state, 36.dp)
    if (isWide) IconButton(R.drawable.ic_next, string(R.string.next), actionRunCallback<NextAction>(), 36.dp)
}

/** 2×1: 제목 아래에 전체 조작. */
@Composable
private fun Pill(frame: WidgetFrame, size: DpSize) = Column(
    modifier = GlanceModifier.fillMaxSize().padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Titles(frame, GlanceModifier.fillMaxWidth().padding(horizontal = 4.dp), titleSize = 14.sp, showArtist = false)
    Spacer(GlanceModifier.height(4.dp))
    Controls(frame.state, size.width - 24.dp, playSize = 36.dp)
}

/** 4×1: 표지 옆에 제목과 전체 조작. */
@Composable
private fun Bar(frame: WidgetFrame, size: DpSize) = Row(
    modifier = GlanceModifier.fillMaxSize().padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val coverSize = size.height - 20.dp
    TrackCover(frame, coverSize)
    Column(modifier = GlanceModifier.defaultWeight().padding(start = 12.dp)) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Titles(frame, GlanceModifier.defaultWeight(), titleSize = 15.sp, showArtist = false)
            LikeButton(frame.state, 34.dp)
        }
        Spacer(GlanceModifier.height(2.dp))
        Controls(frame.state, size.width - coverSize - 32.dp, playSize = 38.dp)
    }
}

/** 2×2: 표지와 좋아요, 제목, 전체 조작을 세로로. */
@Composable
private fun Square(frame: WidgetFrame, size: DpSize) = Column(
    modifier = GlanceModifier.fillMaxSize().padding(horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        TrackCover(frame, (size.height - 128.dp).coerceIn(40.dp, size.width - 72.dp))
        Spacer(GlanceModifier.defaultWeight())
        LikeButton(frame.state, 40.dp)
    }
    Spacer(GlanceModifier.height(8.dp))
    Titles(frame, GlanceModifier.fillMaxWidth(), titleSize = 15.sp, showArtist = false)
    Spacer(GlanceModifier.height(6.dp))
    Controls(frame.state, size.width - 28.dp, playSize = 40.dp)
}

/** 4×2: 남는 높이를 표지가 모두 쓰고, 아래에 넓은 조작 줄. */
@Composable
private fun Card(frame: WidgetFrame, size: DpSize) = Column(
    modifier = GlanceModifier.fillMaxSize().padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Header(frame, coverSize = (size.height - 122.dp).coerceIn(48.dp, 170.dp), titleSize = 20.sp)
    Spacer(GlanceModifier.height(10.dp))
    Progress(frame.state)
    Spacer(GlanceModifier.height(4.dp))
    Controls(frame.state, size.width - 32.dp, playSize = 56.dp)
}

/** 4×3 이상: 4×2 내용에, 들어가는 만큼 다음 곡 목록을 더한다. */
@Composable
private fun Large(frame: WidgetFrame, size: DpSize) = Column(
    modifier = GlanceModifier.fillMaxSize().padding(16.dp),
) {
    Header(frame, coverSize = 84.dp, titleSize = 19.sp)
    Spacer(GlanceModifier.height(8.dp))
    Progress(frame.state)
    Controls(frame.state, size.width - 32.dp, playSize = 48.dp)
    Spacer(GlanceModifier.height(2.dp))
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(string(R.string.up_next), GlanceModifier.defaultWeight(), style = TextStyle(color = Muted, fontSize = 12.sp))
        IconButton(R.drawable.ic_refresh, string(R.string.refresh), actionRunCallback<RefreshAction>(), 28.dp, Muted)
    }
    val state = frame.state
    if (state.upNext.isEmpty()) {
        // 좋아요를 모른다는 것은 로그인하지 않았다는 뜻이다.
        val message = if (state.isLiked == null) string(R.string.widget_login) else string(R.string.up_next_empty)
        Text(message, style = TextStyle(color = Muted, fontSize = 13.sp))
    }
    // 위에서 쓴 높이(여백 32, 표지 84, 시간 18, 조작 48, 간격 10, 제목 줄 28)를 빼고 남는 만큼만 보여 준다.
    val rows = ((size.height - 220.dp) / UP_NEXT_ROW).toInt().coerceAtLeast(1)
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        state.upNext.take(rows).forEach { UpNextRow(it, frame.thumbnails[it.artUrl]) }
    }
}

@Composable
private fun UpNextRow(next: UpNext, thumbnail: Bitmap?) {
    val base = GlanceModifier.fillMaxWidth().height(UP_NEXT_ROW).cornerRadius(10.dp)
    val modifier = next.uri?.let {
        base.clickable(actionRunCallback<PlayUpNextAction>(actionParametersOf(PlayUpNextAction.URI to it)))
    } ?: base
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Cover(thumbnail, 38.dp, radius = 6.dp)
        Column(modifier = GlanceModifier.defaultWeight().padding(start = 12.dp)) {
            TitleLine(next)
            Text(next.artist, style = TextStyle(color = Muted, fontSize = 12.sp), maxLines = 1)
        }
    }
}

@Composable
private fun Header(frame: WidgetFrame, coverSize: Dp, titleSize: TextUnit) =
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TrackCover(frame, coverSize, radius = 12.dp)
        Titles(frame, GlanceModifier.defaultWeight().padding(start = 16.dp), titleSize, showArtist = true)
        LikeButton(frame.state, 44.dp)
    }

@Composable
private fun Titles(frame: WidgetFrame, modifier: GlanceModifier, titleSize: TextUnit, showArtist: Boolean) = Box(modifier) {
    Moving(frame.transition) { TitleLines(frame.state, titleSize, showArtist) }
}

@Composable
private fun TitleLines(state: WidgetState, titleSize: TextUnit, showArtist: Boolean) =
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Text(
            state.title,
            style = TextStyle(color = White, fontSize = titleSize, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        // 발음이 없는 곡은 그 자리에 가수를 보여 줘 빈 줄을 만들지 않는다.
        state.reading?.let {
            Text(it, style = TextStyle(color = Accent, fontSize = (titleSize.value - 1).sp), maxLines = 1)
        }
        if (showArtist || state.reading == null) {
            Text(state.artist, style = TextStyle(color = Muted, fontSize = 13.sp), maxLines = 1)
        }
    }

/** 곡이 바뀌는 순간이면 내용을 옆에서 밀어 넣는다. */
@Composable
private fun Moving(transition: Transition?, content: @Composable () -> Unit) {
    if (transition == null) return content()
    val layout = if (transition.isForward) R.layout.widget_motion_next else R.layout.widget_motion_previous
    AndroidRemoteViews(RemoteViews(LocalContext.current.packageName, layout), R.id.widget_motion, content = content)
}

/** 바뀌는 순간에는 이전 표지를 깔고 그 위로 새 표지를 들인다. */
@Composable
private fun TrackCover(frame: WidgetFrame, size: Dp, radius: Dp = 10.dp) = Box(GlanceModifier.size(size).cornerRadius(radius)) {
    if (frame.transition != null) Cover(frame.transition.previousArt, size, radius)
    Moving(frame.transition) { Cover(frame.art, size, radius) }
}

/** 시간바를 그리는 크기인지. */
fun showsProgress(size: DpSize): Boolean = size.width >= WIDE && size.height >= TWO_ROWS

/** 흐른 시간은 스스로 올라가고, 막대는 WidgetUpdater 가 몇 초마다 옮긴다. */
@Composable
private fun Progress(state: WidgetState) {
    if (state.durationMs <= 0) return Spacer(GlanceModifier.height(18.dp))
    val now = SystemClock.elapsedRealtime()
    val position = state.positionAt(now)
    val elapsed = RemoteViews(LocalContext.current.packageName, R.layout.widget_elapsed)
    elapsed.setChronometer(R.id.widget_elapsed, now - position, null, state.isPlaying)
    // 멈춰 있어도 홈 화면이 위젯을 다시 붙이면 그때 시각으로 계산하므로 글자를 직접 넣는다.
    if (!state.isPlaying) elapsed.setTextViewText(R.id.widget_elapsed, DateUtils.formatElapsedTime(position / 1000))
    Row(modifier = GlanceModifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
        AndroidRemoteViews(elapsed, GlanceModifier.width(38.dp))
        LinearProgressIndicator(
            progress = position.toFloat() / state.durationMs,
            modifier = GlanceModifier.defaultWeight().height(4.dp),
            color = White,
            backgroundColor = Placeholder,
        )
        Text(
            DateUtils.formatElapsedTime(state.durationMs / 1000),
            GlanceModifier.width(42.dp),
            style = TextStyle(color = Muted, fontSize = 11.sp, textAlign = TextAlign.End),
            maxLines = 1,
        )
    }
}

@Composable
private fun TitleLine(next: UpNext) {
    val text = SpannableStringBuilder(next.title)
    if (next.reading != null) {
        text.append(" (${next.reading})", ForegroundColorSpan(Night.Moon.toArgb()), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    val line = RemoteViews(LocalContext.current.packageName, R.layout.widget_line)
    line.setTextViewText(R.id.widget_line, text)
    AndroidRemoteViews(line)
}

@Composable
private fun Cover(art: Bitmap?, size: Dp, radius: Dp = 10.dp) {
    val modifier = GlanceModifier.size(size).cornerRadius(radius)
    if (art == null) {
        Box(modifier.background(Placeholder)) {}
    } else {
        Image(ImageProvider(art), contentDescription = null, modifier = modifier, contentScale = ContentScale.Fit)
    }
}

/** 믹스·이전·재생·다음·반복. 주어진 너비에 고르게 편다. */
@Composable
private fun Controls(state: WidgetState, width: Dp, playSize: Dp) = Row(
    modifier = GlanceModifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
) {
    val iconSize = ((width - playSize) / 4).coerceAtMost(48.dp)
    // 로그인하지 않아 상태를 모르면 자리만 비워 둔다.
    Slot { state.shuffle?.let { ShuffleButton(it, iconSize) } }
    Slot { IconButton(R.drawable.ic_previous, string(R.string.previous), actionRunCallback<PreviousAction>(), iconSize) }
    PlayButton(state, playSize)
    Slot { IconButton(R.drawable.ic_next, string(R.string.next), actionRunCallback<NextAction>(), iconSize) }
    Slot { state.repeat?.let { RepeatButton(it, iconSize) } }
}

@Composable
private fun RowScope.Slot(content: @Composable () -> Unit) =
    Box(GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center, content = content)

@Composable
private fun ShuffleButton(isOn: Boolean, size: Dp) = IconButton(
    icon = R.drawable.ic_shuffle,
    label = if (isOn) string(R.string.shuffle_off) else string(R.string.shuffle_on),
    action = actionRunCallback<ShuffleAction>(),
    size = size,
    tint = if (isOn) Accent else Muted,
)

@Composable
private fun RepeatButton(mode: String, size: Dp) = IconButton(
    icon = if (mode == "track") R.drawable.ic_repeat_one else R.drawable.ic_repeat,
    label = when (mode) {
        "off" -> string(R.string.repeat_all)
        "context" -> string(R.string.repeat_track)
        else -> string(R.string.repeat_off)
    },
    action = actionRunCallback<RepeatAction>(),
    size = size,
    tint = if (mode == "off") Muted else Accent,
)

@Composable
private fun PlayButton(state: WidgetState, size: Dp) = Box(
    modifier = GlanceModifier.size(size).cornerRadius(size / 2).background(White)
        .clickable(actionRunCallback<TogglePlayAction>()),
    contentAlignment = Alignment.Center,
) {
    Image(
        ImageProvider(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
        contentDescription = if (state.isPlaying) string(R.string.pause) else string(R.string.play),
        modifier = GlanceModifier.size(size * 0.58f),
        colorFilter = ColorFilter.tint(Ink),
    )
}

@Composable
private fun LikeButton(state: WidgetState, size: Dp) {
    val isLiked = state.isLiked ?: return
    IconButton(
        icon = if (isLiked) R.drawable.ic_heart else R.drawable.ic_heart_outline,
        label = if (isLiked) string(R.string.unlike) else string(R.string.like),
        action = actionRunCallback<LikeAction>(),
        size = size,
        tint = if (isLiked) Accent else White,
    )
}

@Composable
private fun IconButton(icon: Int, label: String, action: Action, size: Dp, tint: ColorProvider = White) = Box(
    modifier = GlanceModifier.size(size).cornerRadius(size / 2).clickable(action),
    contentAlignment = Alignment.Center,
) {
    Image(
        ImageProvider(icon),
        contentDescription = label,
        modifier = GlanceModifier.size(size * 0.6f),
        colorFilter = ColorFilter.tint(tint),
    )
}
