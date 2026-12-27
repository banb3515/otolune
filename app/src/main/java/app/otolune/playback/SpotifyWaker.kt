package app.otolune.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.service.media.MediaBrowserService
import android.util.Log
import android.view.KeyEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 꺼진 Spotify 를 화면을 열지 않고 깨워 듣던 곡을 이어 재생한다.
 * 이어폰 단추 같은 일반 재생 신호는 마지막에 등록된 다른 음악 앱으로 갈 수 있어, Spotify 에만 직접 연결한다.
 */
class SpotifyWaker(private val context: Context, private val phone: PhoneSession) {
    private val lock = Mutex()

    /** 휴대폰의 재생 세션이 생기면 true. 이미 있으면 아무 일도 하지 않는다. */
    suspend fun wake(): Boolean = lock.withLock {
        if (phone.controls != null) return true
        withContext(Dispatchers.Main) { playThroughBrowser() || playThroughButton() }
            .also { if (!it) Log.w(TAG, "Spotify 를 깨우지 못했습니다.") }
    }

    private suspend fun playThroughBrowser(): Boolean {
        val service = context.packageManager
            .queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(SPOTIFY_PACKAGE), 0)
            .firstOrNull()?.serviceInfo ?: return false
        val connected = CompletableDeferred<Boolean>()
        val browser = MediaBrowser(
            context,
            ComponentName(service.packageName, service.name),
            object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() { connected.complete(true) }
                override fun onConnectionFailed() { connected.complete(false) }
            },
            null,
        )
        browser.connect()
        try {
            if (withTimeoutOrNull(CONNECT_MS) { connected.await() } != true) {
                Log.i(TAG, "Spotify 가 연결을 받지 않아 재생 단추 신호를 보냅니다.")
                return false
            }
            MediaController(context, browser.sessionToken).transportControls.play()
            // 재생이 시작되기 전에 끊으면 Spotify 가 다시 꺼질 수 있다.
            return isPlaying()
        } finally {
            browser.disconnect()
        }
    }

    private suspend fun playThroughButton(): Boolean {
        val button = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(SPOTIFY_PACKAGE)
        val receiver = context.packageManager.queryBroadcastReceivers(button, 0).firstOrNull()?.activityInfo ?: return false
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { action ->
            context.sendBroadcast(
                Intent(button).setComponent(ComponentName(receiver.packageName, receiver.name))
                    .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY)),
            )
        }
        return isPlaying()
    }

    private suspend fun isPlaying(): Boolean =
        withTimeoutOrNull(PLAY_MS) { phone.state.first { it?.isPlaying == true } } != null

    private companion object {
        const val TAG = "SpotifyWaker"
        const val CONNECT_MS = 5_000L
        const val PLAY_MS = 6_000L
    }
}
