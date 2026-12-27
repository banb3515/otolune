package app.otolune.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import app.otolune.R
import app.otolune.playback.NowPlaying

private const val COVER_SHARE = 0.42f
private val CONTROLS_WIDTH = 620.dp
private val LARGE_SCREEN = 600.dp

/** 반쯤 접었다고 볼 각도. 갤럭시의 센서는 0, 90, 180 만 알려 준다. */
private val HALF_ANGLES = 30f..150f

/** 책상에 세워 둔 자세. hinge 는 안쪽 화면의 접힌 자리이고, 바깥 화면으로 세웠으면 null 이다. */
data class DeskPose(val hinge: Rect?)

/**
 * 안쪽 화면을 노트북처럼 세웠거나, 바깥 화면을 가로로 세웠거나, 충전하면서 가로로 두었을 때의 자세.
 * 그렇지 않거나 isEnabled 가 아니면 null 이다. width 와 height 는 앱이 쓰는 자리의 크기다.
 */
@Composable
fun rememberDeskPose(isEnabled: Boolean, width: Dp, height: Dp): DeskPose? {
    val activity = LocalActivity.current ?: return null
    val folds by produceState<List<FoldingFeature>?>(null, activity) {
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
            value = info.displayFeatures.filterIsInstance<FoldingFeature>()
        }
    }
    val isHalfOpen = rememberIsHalfFolded(activity)
    val isCharging = rememberIsCharging(activity)
    val inner = (folds ?: return null).firstOrNull()
    if (!isEnabled) return null
    // 바깥 화면에는 접힌 자리가 없다. 태블릿처럼 큰 화면은 충전해도 바꾸지 않는다.
    if (inner == null) {
        val isCharged = isCharging && min(width, height) < LARGE_SCREEN
        if (isCharged) RotateFreely(activity, ActivityInfo.SCREEN_ORIENTATION_SENSOR)
        return if (width > height && (isHalfOpen || isCharged)) DeskPose(hinge = null) else null
    }
    // 갤럭시는 반쯤 접어도 다 펼쳤다고 알려 줄 때가 있어 각도도 직접 본다.
    if (!isHalfOpen && inner.state != FoldingFeature.State.HALF_OPENED) return null
    RotateFreely(activity, ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR)
    return if (inner.orientation == FoldingFeature.Orientation.HORIZONTAL) DeskPose(inner.bounds) else null
}

@Composable
private fun rememberIsCharging(context: Context): Boolean {
    var isCharging by remember(context) { mutableStateOf(false) }
    LifecycleStartEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // 배터리 보호로 충전이 멈춰도 꽂혀 있으면 충전 중으로 본다.
                isCharging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }
    return isCharging
}

@Composable
private fun rememberIsHalfFolded(activity: Activity): Boolean {
    var isHalf by remember(activity) { mutableStateOf(false) }
    LifecycleStartEffect(activity) {
        val sensors = activity.getSystemService(SensorManager::class.java)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                isHalf = event.values[0] in HALF_ANGLES
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        sensors.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        onStopOrDispose { sensors.unregisterListener(listener) }
    }
    return isHalf
}

/** 자동 회전을 꺼 두면 세워도 화면이 돌지 않으므로, 세워 둘 만한 동안에만 돌게 한다. */
@Composable
private fun RotateFreely(activity: Activity, orientation: Int) = DisposableEffect(activity, orientation) {
    activity.requestedOrientation = orientation
    onDispose { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
}

/** 책상에 세워 둔 화면. */
@Composable
fun DeskScreen(model: AppViewModel, track: NowPlaying, cover: ImageBitmap?, pose: DeskPose, onClose: () -> Unit) {
    KeepScreenOn(track.isPlaying || rememberIsCharging(LocalContext.current))
    Box(Modifier.fillMaxSize().ambient(LocalGlow.current, strength = 1f)) {
        if (pose.hinge == null) OuterDesk(model, track, cover, onClose) else InnerDesk(model, track, cover, pose.hinge, onClose)
    }
}

/** 세워진 위쪽에는 표지와 제목을, 바닥에 놓인 아래쪽에는 조작 단추를 둔다. */
@Composable
private fun InnerDesk(model: AppViewModel, track: NowPlaying, cover: ImageBitmap?, hinge: Rect, onClose: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    Box(Modifier.fillMaxWidth().height(with(density) { hinge.top.toDp() }).statusBarsPadding()) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
            val size = min(maxHeight, maxWidth * COVER_SHARE)
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
                TrackCover(cover, size, corner = 16.dp)
                DeskTitles(track, MaterialTheme.typography.displaySmall, Modifier.weight(1f))
            }
        }
        CloseIcon(Modifier.align(Alignment.TopEnd).padding(8.dp), onClose)
    }
    Spacer(Modifier.height(with(density) { hinge.height().toDp() }))
    Box(Modifier.fillMaxWidth().weight(1f).navigationBarsPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = CONTROLS_WIDTH).padding(horizontal = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { KaraokeLine(model, KaraokeTarget(track.title, track.artist)) }
                DeskLike(model, track)
            }
            SeekBar(track, model::seek)
            PlayerControls(model, track)
            PlayerFooter(model, track)
        }
    }
}

/** 바깥 화면은 낮고 넓어서 표지 옆에 나머지를 모두 둔다. */
@Composable
private fun OuterDesk(model: AppViewModel, track: NowPlaying, cover: ImageBitmap?, onClose: () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 8.dp)) {
        val size = min(maxHeight, maxWidth * COVER_SHARE)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            TrackCover(cover, size, corner = 16.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DeskTitles(track, MaterialTheme.typography.headlineMedium, Modifier.weight(1f))
                    DeskLike(model, track)
                    CloseIcon(Modifier, onClose)
                }
                SeekBar(track, model::seek)
                PlayerControls(model, track)
                PlayerFooter(model, track)
            }
        }
    }

@Composable
private fun DeskTitles(track: NowPlaying, titleStyle: TextStyle, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(track.title, Modifier.basicMarquee(), style = titleStyle, maxLines = 1)
    rememberReading(track.title)?.let {
        Text(it, Modifier.basicMarquee(), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
    }
    Text(
        artistsWithReading(track.artist),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun DeskLike(model: AppViewModel, track: NowPlaying) {
    val liked by model.playback.liked.collectAsState()
    val uri = track.uri ?: return
    val isLiked = liked[uri] ?: return
    LikeIcon(isLiked, iconSize = 28.dp) { model.toggleLike(uri) }
}

@Composable
private fun CloseIcon(modifier: Modifier, onClose: () -> Unit) =
    ActionIcon(R.drawable.ic_close, stringResource(R.string.desk_close), modifier, onClick = onClose)

/** 세워 두고 보는 화면이라 재생하거나 충전하는 동안에는 꺼지지 않게 한다. */
@Composable
private fun KeepScreenOn(isOn: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, isOn) {
        view.keepScreenOn = isOn
        onDispose { view.keepScreenOn = false }
    }
}
