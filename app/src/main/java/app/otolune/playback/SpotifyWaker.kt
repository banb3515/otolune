package app.otolune.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.provider.Settings
import android.service.media.MediaBrowserService
import android.util.Log
import android.view.KeyEvent
import app.otolune.MainActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 꺼진 Spotify 를 화면을 열지 않고 깨워 듣던 곡을 이어 재생한다.
 * 이어폰 단추 같은 일반 재생 신호는 마지막에 등록된 다른 음악 앱으로 갈 수 있어, Spotify 에만 직접 연결한다.
 */
class SpotifyWaker(private val context: Context, private val phone: PhoneSession) : LocalSpotify {
    private val lock = Mutex()

    override val deviceName: String? get() = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
    override val isAwake: Boolean? get() = if (phone.hasPermission()) phone.controls != null else null
    override val isPlaying: Boolean get() = phone.state.value?.isPlaying == true

    override suspend fun awaitPlaying(): Boolean? = if (phone.hasPermission()) waitForPlaying() else null

    /** 휴대폰의 재생 세션이 생기면 true. 이미 있으면 아무 일도 하지 않는다. */
    suspend fun wake(): Boolean = lock.withLock {
        if (phone.controls != null) return true
        withContext(Dispatchers.Main) { playThroughBrowser() || playThroughButton() }
            .also { if (!it) Log.w(TAG, "Spotify 를 깨우지 못했습니다.") }
    }

    override suspend fun resume(): Boolean {
        val controls = phone.controls ?: return wake()
        controls.play()
        return waitForPlaying()
    }

    override suspend fun wakeFor(canOpen: () -> Boolean, attempt: suspend () -> Boolean): Boolean = lock.withLock {
        val isPlayed = withTimeoutOrNull(WAKE_MS) {
            withContext(Dispatchers.Main) { wakeQuietly(attempt) || (canOpen() && openBriefly() && attempt()) }
        } == true
        if (!isPlayed) Log.w(TAG, "휴대폰의 Spotify 에서 재생하지 못했습니다.")
        isPlayed
    }

    private suspend fun wakeQuietly(attempt: suspend () -> Boolean): Boolean {
        // 연결만으로 켜지면 듣던 곡이 새어 나오지 않는다. 켜지지 않을 때만 재생 신호를 보낸다.
        val isPlayed = withBrowser { controls ->
            attempt() || run {
                controls.play()
                attempt()
            }
        }
        return isPlayed ?: (pressPlay() && attempt())
    }

    /** 화면 없이 깨우지 못하면 Spotify 를 열었다가 켜지는 대로 이 앱으로 돌아온다. */
    private suspend fun openBriefly(): Boolean {
        val spotify = context.packageManager.getLaunchIntentForPackage(SPOTIFY_PACKAGE) ?: return false
        Log.i(TAG, "화면 없이 깨우지 못해 Spotify 를 잠깐 엽니다.")
        context.startActivity(spotify.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            // 화면을 떠난 지 오래된 앱은 스스로 다시 뜰 수 없어, 재생까지 기다리지 않고 돌아온다.
            delay(OPEN_MS)
            withTimeoutOrNull(OPEN_MS) { phone.state.first { it != null } }
        } finally {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return true
    }

    private suspend fun playThroughBrowser(): Boolean = withBrowser { controls ->
        controls.play()
        // 재생이 시작되기 전에 끊으면 Spotify 가 다시 꺼질 수 있다.
        waitForPlaying()
    } == true

    /** Spotify 에 연결해 둔 동안 block 을 부른다. 연결하지 못하면 null 이다. */
    private suspend fun <T> withBrowser(block: suspend (MediaController.TransportControls) -> T): T? {
        val service = context.packageManager
            .queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(SPOTIFY_PACKAGE), 0)
            .firstOrNull()?.serviceInfo ?: return null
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
                return null
            }
            return block(MediaController(context, browser.sessionToken).transportControls)
        } finally {
            browser.disconnect()
        }
    }

    private suspend fun playThroughButton(): Boolean = pressPlay() && waitForPlaying()

    private fun pressPlay(): Boolean {
        val button = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(SPOTIFY_PACKAGE)
        val receiver = context.packageManager.queryBroadcastReceivers(button, 0).firstOrNull()?.activityInfo ?: return false
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { action ->
            context.sendBroadcast(
                Intent(button).setComponent(ComponentName(receiver.packageName, receiver.name))
                    .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY)),
            )
        }
        return true
    }

    private suspend fun waitForPlaying(): Boolean {
        if (!phone.hasPermission()) {
            // 재생되는지 알 길이 없어, 켜질 만큼만 기다리고 된 것으로 본다.
            delay(BLIND_MS)
            return true
        }
        return withTimeoutOrNull(PLAY_MS) { phone.state.first { it?.isPlaying == true } } != null
    }

    private companion object {
        const val TAG = "SpotifyWaker"
        const val CONNECT_MS = 5_000L
        const val PLAY_MS = 6_000L
        const val OPEN_MS = 2_000L
        const val BLIND_MS = 3_000L

        /** 곡을 누른 사람이 기다려 줄 만한 시간. */
        const val WAKE_MS = 30_000L
    }
}
