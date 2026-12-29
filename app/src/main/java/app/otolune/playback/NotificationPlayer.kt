package app.otolune.playback

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import app.otolune.MainActivity
import app.otolune.R
import app.otolune.Settings
import app.otolune.reading.PronunciationStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch

/**
 * 알림창에 발음을 붙인 플레이어를 띄운다. Spotify 앱이 띄운 플레이어의 글자는 바꿀 수 없어서,
 * 휴대폰의 Spotify 재생 상태를 그대로 비추는 미디어 세션을 따로 만든다. 소리는 내지 않는다.
 */
class NotificationPlayer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val phone: PhoneSession,
    private val playback: PlaybackRepository,
    private val pronunciation: PronunciationStore,
    private val options: Settings,
    private val waker: SpotifyWaker,
) {
    private data class Shown(val track: NowPlaying, val title: String, val isLiked: Boolean?)

    private val manager = context.getSystemService(NotificationManager::class.java)
    private val _isEnabled = MutableStateFlow(options[ENABLED] != OFF)
    private var session: MediaSession? = null
    private var shown: Shown? = null

    /** 불러오는 중으로 바꾸고 기다리다 끊겼으면 true. 같은 상태가 다시 와도 마저 바꿔야 한다. */
    private var isHalfShown = false

    /** 앱이 얼지 않게 붙들고 있는 서비스. */
    private var service: PlayerService? = null
    private var isServiceStarting = false
    private var latest: Notification? = null

    /** 서비스에 걸 알림. 시작을 부탁한 뒤 앱이 새로 켜졌으면 아직 곡이 없어 빈 알림을 준다. */
    fun latest(): Notification = latest ?: Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).build()

    /** 사용자가 밀어서 지웠으면 다시 재생할 때까지 띄우지 않는다. */
    private var isDismissed = false

    /** 마지막으로 재생을 알린 뒤 Spotify 가 곡을 다시 불러왔다. */
    private var hasReloaded = false

    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    fun setEnabled(isEnabled: Boolean) {
        options.put(mapOf(ENABLED to if (isEnabled) null else OFF))
        _isEnabled.value = isEnabled
    }

    fun start() {
        createChannel()
        val dismissed = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                isDismissed = true
                hide()
            }
        }
        ContextCompat.registerReceiver(context, dismissed, IntentFilter(DISMISSED), ContextCompat.RECEIVER_NOT_EXPORTED)
        // Spotify 가 꺼져 세션이 사라지면 마지막 곡을 멈춘 모습으로 남긴다.
        val lastKnown = phone.state.scan<NowPlaying?, NowPlaying?>(null) { before, now -> now ?: before?.paused() }
        scope.launch {
            combine(lastKnown, playback.state, playback.liked, _isEnabled, pronunciation.revision) { phoneTrack, merged, liked, isEnabled, _ ->
                // 휴대폰 세션에는 곡 주소가 없을 때가 있어, 같은 곡이면 합친 상태에서 가져온다.
                val uri = phoneTrack?.uri ?: merged?.uri?.takeIf { merged.isSameTrack(phoneTrack) }
                if (phoneTrack?.isPlaying == true) isDismissed = false
                phoneTrack?.takeIf { isEnabled && !isDismissed }?.copy(uri = uri) to liked[uri]
            }.distinctUntilChanged().collectLatest { (track, isLiked) ->
                if (track?.isLoading == true) hasReloaded = true
                shown?.let { delay(settleMs(it.track, track, hasReloaded)) }
                if (track == null) hide() else show(track, isLiked)
            }
        }
    }

    fun onLanguageChanged() {
        createChannel()
        // 좋아요 단추의 이름이 남아 있지 않게 한다.
        shown?.let { session?.setPlaybackState(stateOf(it)) }
    }

    /** 이미 있으면 이름만 바뀐다. */
    private fun createChannel() = manager.createNotificationChannel(
        NotificationChannel(CHANNEL, context.getString(R.string.player_channel), NotificationManager.IMPORTANCE_LOW),
    )

    private fun NowPlaying.paused(): NowPlaying {
        val now = SystemClock.elapsedRealtime()
        return copy(isPlaying = false, isLoading = false, positionMs = positionAt(now), measuredAt = now)
    }

    /** 미디어 세션이 붙은 알림은 Android 13 이상에서도 알림 권한 없이 표시된다. */
    @SuppressLint("NotificationPermission")
    private suspend fun show(track: NowPlaying, isLiked: Boolean?) {
        // 기다리는 사이에 밀어서 지웠을 수 있다.
        if (isDismissed) return
        if (shown != null) keepAlive()
        val reading = pronunciation.reading(track.title)
        val next = Shown(track, if (reading == null) track.title else "${track.title} ($reading)", isLiked)
        val before = shown
        if (next == before && !isHalfShown) return
        val session = session ?: createSession().also { session = it }

        val isSameCard = before != null && before.title == next.title && before.track.artist == track.artist &&
            before.track.art === track.art && before.track.durationMs == track.durationMs
        if (!isSameCard) session.setMetadata(metadataOf(next))
        // 시스템은 방금 재생을 시작한 플레이어를 앞에 둔다. 같은 곡을 처음부터 틀면 우리는 달라진 것이 없어
        // Spotify 뒤로 밀리므로, 불러오는 중을 거쳐 Spotify 보다 늦게 재생을 시작한다.
        val isStarting = track.isPlaying && !track.isLoading
        if (isStarting && hasReloaded && before != null && !before.track.isLoading) {
            isHalfShown = true
            session.setPlaybackState(stateOf(next.copy(track = track.copy(isLoading = true))))
            delay(SETTLE_MS)
        }
        session.setPlaybackState(stateOf(next))
        isHalfShown = false
        if (!track.isLoading) hasReloaded = false
        // 재생 위치만 바뀌었으면 알림은 그대로 둔다.
        if (!isSameCard || before.track.isPlaying != track.isPlaying) post(notificationOf(next, session))
        shown = next
    }

    @SuppressLint("NotificationPermission")
    private fun post(notification: Notification) {
        latest = notification
        manager.notify(ID, notification)
        keepAlive()
    }

    private fun keepAlive() {
        if (service != null || isServiceStarting) return
        try {
            context.startForegroundService(Intent(context, PlayerService::class.java))
            isServiceStarting = true
        } catch (e: IllegalStateException) {
            // 화면 뒤에서는 시스템이 막을 때가 있다. 알림은 이미 떴고, 다음에 바뀔 때 다시 해 본다.
            Log.i(TAG, "플레이어 서비스를 지금은 시작할 수 없습니다: ${e.message}")
        }
    }

    fun attach(started: PlayerService) {
        isServiceStarting = false
        service = started
        if (shown == null) release()
    }

    fun detach(stopped: PlayerService) {
        isServiceStarting = false
        if (service === stopped) service = null
    }

    private fun release() {
        service?.run {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        service = null
    }

    private fun hide() {
        release()
        manager.cancel(ID)
        session?.release()
        session = null
        shown = null
    }

    private fun createSession() = MediaSession(context, TAG).apply {
        setCallback(callback)
        setSessionActivity(openApp())
        isActive = true
    }

    private val callback = object : MediaSession.Callback() {
        // 다른 기기에서 듣는 중이어도 이 플레이어는 휴대폰의 Spotify 만 조작한다.
        override fun onPlay() = onPhone { play() }
        override fun onPause() { phone.controls?.pause() }
        override fun onSkipToNext() = onPhone { skipToNext() }
        override fun onSkipToPrevious() = onPhone { skipToPrevious() }
        override fun onSeekTo(pos: Long) { phone.controls?.seekTo(pos) }
        override fun onCustomAction(action: String, extras: Bundle?) {
            val uri = shown?.track?.uri ?: return
            if (action == LIKE) scope.launch { playback.toggleLike(uri) }
        }
    }

    /** Spotify 가 꺼져 있으면 깨운 뒤 조작한다. */
    private fun onPhone(command: MediaController.TransportControls.() -> Unit) {
        scope.launch {
            if (phone.controls == null) waker.wake()
            phone.controls?.command()
        }
    }

    private fun metadataOf(shown: Shown): MediaMetadata = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, shown.title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, shown.track.artist)
        .putString(MediaMetadata.METADATA_KEY_ALBUM, shown.track.album)
        .putLong(MediaMetadata.METADATA_KEY_DURATION, shown.track.durationMs)
        .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, shown.track.art)
        .build()

    private fun stateOf(shown: Shown): PlaybackState {
        val track = shown.track
        val builder = PlaybackState.Builder()
            .setActions(ACTIONS)
            .setState(sessionState(track), track.positionMs, if (track.isPlaying && !track.isLoading) 1f else 0f, track.measuredAt)
        if (shown.isLiked != null) {
            val icon = if (shown.isLiked) R.drawable.ic_heart else R.drawable.ic_heart_outline
            builder.addCustomAction(LIKE, context.getString(if (shown.isLiked) R.string.unlike else R.string.like), icon)
        }
        return builder.build()
    }

    private fun notificationOf(shown: Shown, session: MediaSession): Notification = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(shown.title)
        .setContentText(shown.track.artist)
        .setLargeIcon(shown.track.art)
        .setContentIntent(openApp())
        .setDeleteIntent(PendingIntent.getBroadcast(context, 0, Intent(DISMISSED).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE))
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setOngoing(shown.track.isPlaying)
        .setShowWhen(false)
        .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
        .build()

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ID = 1
        private const val TAG = "OtolunePlayer"
        private const val CHANNEL = "player"
        private const val LIKE = "like"
        private const val DISMISSED = "app.otolune.PLAYER_DISMISSED"
        private const val ENABLED = "enabled"
        private const val OFF = "off"
        private const val ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO
    }
}

fun sessionState(track: NowPlaying): Int = when {
    track.isLoading -> PlaybackState.STATE_BUFFERING
    track.isPlaying -> PlaybackState.STATE_PLAYING
    else -> PlaybackState.STATE_PAUSED
}

private const val SETTLE_MS = 100L
private const val PAUSE_MS = 300L
private const val RAISE_MS = 600L

/**
 * 알림창을 고치기 전에 기다리는 시간. 곡이 바뀌는 동안 정보가 여러 번 나뉘어 와서 잠잠해진 뒤 한 번만 알린다.
 *
 * 시스템은 마지막에 바뀐 플레이어를 앞에 두는데, Spotify 가 바뀌고 그 카드가 다 만들어지기까지 0.3초쯤 걸린다.
 * 그보다 먼저 바꾸면 발음이 없는 Spotify 플레이어가 다시 앞으로 나오므로 넉넉히 기다린다.
 */
fun settleMs(before: NowPlaying, now: NowPlaying?, hasReloaded: Boolean): Long = when {
    now == null || now.isLoading -> SETTLE_MS
    !now.isPlaying -> if (before.isPlaying) PAUSE_MS else SETTLE_MS
    hasReloaded || !before.isPlaying || before.isLoading -> RAISE_MS
    !now.isSameTrack(before) || now.art !== before.art -> RAISE_MS
    else -> SETTLE_MS
}
