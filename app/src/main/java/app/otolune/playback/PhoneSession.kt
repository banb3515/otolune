package app.otolune.playback

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import app.otolune.App
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val SPOTIFY_PACKAGE = "com.spotify.music"

/** 휴대폰에 떠 있는 Spotify 앱의 미디어 세션을 따라간다. 곡이 바뀌면 바로 알 수 있고 API 를 쓰지 않는다. */
class PhoneSession(private val context: Context) {
    private val component = ComponentName(context, SpotifySessionListener::class.java)
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow<NowPlaying?>(null)
    val state: StateFlow<NowPlaying?> = _state.asStateFlow()

    private var controller: MediaController? = null

    /** 세션에서 매번 다시 읽으면 같은 표지가 새 비트맵으로 와서, 받은 것을 들고 있는다. */
    private var track: MediaMetadata? = null
    private val _isListening = MutableStateFlow(false)

    /** 휴대폰의 재생을 지켜보고 있는지. 아니면 state 가 null 이어도 꺼졌다는 뜻이 아니다. */
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    /** Spotify 가 꺼지기 직전의 상태. 그 자리에 멈춘 것으로 적는다. */
    var last: NowPlaying? = null
        private set

    val controls: MediaController.TransportControls? get() = controller?.transportControls

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { attach(it.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            // 곡을 넘기는 사이 잠깐 빈 정보가 온다. 그때 화면이 닫히지 않게 이전 곡을 유지한다.
            if (metadata?.title != null) track = metadata
            publish()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = attach(emptyList())
    }

    fun hasPermission(): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    /** 메인 스레드에서 부른다. 알림 접근 권한이 없으면 아무 일도 하지 않는다. */
    fun start() {
        if (_isListening.value || !hasPermission()) return
        manager.addOnActiveSessionsChangedListener(sessionsChanged, component, mainHandler)
        attach(manager.getActiveSessions(component))
        _isListening.value = true
    }

    fun stop() {
        if (!_isListening.value) return
        manager.removeOnActiveSessionsChangedListener(sessionsChanged)
        _isListening.value = false
        attach(emptyList())
    }

    private fun attach(sessions: List<MediaController>) {
        val next = sessions.firstOrNull { it.packageName == SPOTIFY_PACKAGE }
        if (next?.sessionToken == controller?.sessionToken && next != null) return
        controller?.unregisterCallback(callback)
        controller = next
        track = next?.metadata
        next?.registerCallback(callback, mainHandler)
        publish()
    }

    private fun publish() {
        val next = controller?.let(::read)
        if (next == null) _state.value?.let { last = it.pausedAt(SystemClock.elapsedRealtime()) }
        _state.value = next
    }

    private fun read(controller: MediaController): NowPlaying? {
        val metadata = track ?: return null
        val title = metadata.title ?: return null
        val playback = controller.playbackState
        return NowPlaying(
            source = Source.PHONE,
            title = title,
            artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            uri = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.takeIf { it.startsWith("spotify:track:") },
            durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
            positionMs = playback?.position?.coerceAtLeast(0) ?: 0,
            measuredAt = playback?.lastPositionUpdateTime?.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
            isPlaying = playback?.state == PlaybackState.STATE_PLAYING || isLoading(playback?.state),
            isLoading = isLoading(playback?.state),
            art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART),
        )
    }
}

/** 곡을 넘기거나 처음부터 다시 틀면 Spotify 는 잠깐 이 상태가 된다. 멈춤으로 보면 위젯의 재생 단추가 깜빡인다. */
fun isLoading(state: Int?): Boolean = when (state) {
    PlaybackState.STATE_BUFFERING,
    PlaybackState.STATE_SKIPPING_TO_NEXT,
    PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
    PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
    -> true
    else -> false
}

private val MediaMetadata.title: String?
    get() = getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }

/**
 * 미디어 세션을 읽으려면 알림 접근 권한이 있는 서비스가 필요해서 둔다.
 * 알림 내용은 쓰지 않으며, 매니페스트에서 모든 알림 종류를 받지 않도록 막아 두었다.
 */
class SpotifySessionListener : NotificationListenerService() {
    override fun onListenerConnected() = App.graph(this).phoneSession.start()

    override fun onListenerDisconnected() = App.graph(this).phoneSession.stop()
}
