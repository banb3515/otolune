package app.otolune.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import app.otolune.MainActivity
import app.otolune.R
import app.otolune.Settings
import app.otolune.reading.PronunciationStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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
) {
    private data class Shown(val track: NowPlaying, val title: String, val isLiked: Boolean?)

    private val manager = context.getSystemService(NotificationManager::class.java)
    private val _isEnabled = MutableStateFlow(options[ENABLED] != OFF)
    private var session: MediaSession? = null
    private var shown: Shown? = null

    /** 사용자가 밀어서 지웠으면 다시 재생할 때까지 띄우지 않는다. */
    private var isDismissed = false

    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    fun setEnabled(isEnabled: Boolean) {
        options.put(mapOf(ENABLED to if (isEnabled) null else OFF))
        _isEnabled.value = isEnabled
    }

    fun start() {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.player_channel), NotificationManager.IMPORTANCE_LOW),
        )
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
            }.collectLatest { (track, isLiked) -> if (track == null) hide() else show(track, isLiked) }
        }
    }

    private fun NowPlaying.paused(): NowPlaying {
        val now = SystemClock.elapsedRealtime()
        return copy(isPlaying = false, positionMs = positionAt(now), measuredAt = now)
    }

    private suspend fun show(track: NowPlaying, isLiked: Boolean?) {
        val reading = pronunciation.reading(track.title)
        val next = Shown(track, if (reading == null) track.title else "${track.title} ($reading)", isLiked)
        val before = shown
        if (next == before) return
        val session = session ?: createSession().also { session = it }

        val isSameCard = before != null && before.title == next.title && before.track.artist == track.artist &&
            before.track.art === track.art && before.track.durationMs == track.durationMs
        if (!isSameCard) session.setMetadata(metadataOf(next))
        session.setPlaybackState(stateOf(next))
        // 재생 위치만 바뀌었으면 알림은 그대로 둔다.
        if (!isSameCard || before.track.isPlaying != track.isPlaying) manager.notify(ID, notificationOf(next, session))
        shown = next
    }

    private fun hide() {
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
            if (phone.controls == null) wakeSpotify()
            phone.controls?.command()
        }
    }

    /**
     * 이어폰의 재생 단추를 누른 것처럼 알린다. 시스템이 마지막으로 소리를 낸 앱인 Spotify 를 백그라운드에서 켠다.
     * 우리 세션이 켜져 있으면 신호가 되돌아올 수 있어 그동안 꺼 둔다.
     */
    private suspend fun wakeSpotify() {
        session?.isActive = false
        try {
            val audio = context.getSystemService(AudioManager::class.java)
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
            val woke = withTimeoutOrNull(WAKE_MS) { phone.state.first { it != null } }
            if (woke == null) Log.w(TAG, "Spotify 를 깨우지 못했습니다.")
        } finally {
            session?.isActive = true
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
        val state = if (track.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val builder = PlaybackState.Builder()
            .setActions(ACTIONS)
            .setState(state, track.positionMs, if (track.isPlaying) 1f else 0f, track.measuredAt)
        if (shown.isLiked != null) {
            val icon = if (shown.isLiked) R.drawable.ic_heart else R.drawable.ic_heart_outline
            builder.addCustomAction(LIKE, if (shown.isLiked) "좋아요 취소" else "좋아요", icon)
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

    private companion object {
        const val TAG = "OtolunePlayer"
        const val CHANNEL = "player"
        const val ID = 1
        const val LIKE = "like"
        const val DISMISSED = "app.otolune.PLAYER_DISMISSED"
        const val WAKE_MS = 8_000L
        const val ENABLED = "enabled"
        const val OFF = "off"
        const val ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO
    }
}
