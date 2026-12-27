package app.otolune

import android.app.Application
import android.content.Context
import app.otolune.library.LibraryOptions
import app.otolune.playback.NotificationPlayer
import app.otolune.playback.PhoneSession
import app.otolune.playback.PlaybackRepository
import app.otolune.playback.SleepTimer
import app.otolune.reading.JapaneseReader
import app.otolune.reading.PronunciationStore
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.SpotifyAuth
import app.otolune.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

class App : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.phoneSession.start()
        graph.widgetUpdater.start()
        graph.notificationPlayer.start()
        graph.sleepTimer.start()
    }

    companion object {
        fun graph(context: Context): AppGraph = (context.applicationContext as App).graph
    }
}

/** 앱 화면과 위젯이 함께 쓰는 객체들. */
class AppGraph(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http = OkHttpClient()

    private fun settings(name: String) =
        PreferenceSettings(context.getSharedPreferences(name, Context.MODE_PRIVATE))

    val auth = SpotifyAuth(
        EncryptedSettings(settings("spotify")),
        http,
        BuildConfig.SPOTIFY_CLIENT_ID,
        BuildConfig.SPOTIFY_ACCOUNTS_URL,
    )
    val api = SpotifyApi(auth, http, BuildConfig.SPOTIFY_API_URL)
    val phoneSession = PhoneSession(context)
    val playback = PlaybackRepository(scope, phoneSession, api, auth)
    val pronunciation = PronunciationStore(JapaneseReader(), settings("reading_edits"), settings("reading"))
    val sleepTimer = SleepTimer(context, settings("sleep_timer"))
    val library = LibraryOptions(settings("library"))
    val notificationPlayer =
        NotificationPlayer(context, scope, phoneSession, playback, pronunciation, settings("notification_player"))
    val widgetUpdater = WidgetUpdater(context, scope, playback, pronunciation, auth, api, settings("widget"))
}
