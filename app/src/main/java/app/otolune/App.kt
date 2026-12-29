package app.otolune

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import app.otolune.karaoke.KaraokeBook
import app.otolune.karaoke.KaraokeMatcher
import app.otolune.karaoke.KaraokeSource
import app.otolune.library.LibraryIndex
import app.otolune.library.LibraryOptions
import app.otolune.library.SearchHistory
import app.otolune.playback.LastTrack
import app.otolune.playback.NotificationPlayer
import app.otolune.playback.PhoneSession
import app.otolune.playback.PlaybackRepository
import app.otolune.playback.ResumeBook
import app.otolune.playback.ResumeTracker
import app.otolune.playback.SleepTimer
import app.otolune.playback.SpotifyWaker
import app.otolune.reading.JapaneseReader
import app.otolune.reading.PronunciationStore
import app.otolune.reading.ReadingScript
import app.otolune.release.ReleaseWatcher
import app.otolune.release.scheduleReleaseCheck
import app.otolune.spotify.CopyRemover
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.SpotifyAuth
import app.otolune.update.UpdateChecker
import app.otolune.widget.WidgetUpdater
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class App : Application() {
    lateinit var graph: AppGraph
        private set
    private var language = Locale.getDefault()

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.phoneSession.start()
        graph.widgetUpdater.start()
        graph.notificationPlayer.start()
        graph.sleepTimer.start()
        ResumeTracker(graph.resume).start(graph.scope, graph.playback)
        publishShortcuts(this)
        graph.scope.launch { graph.releases.artists.map { it.isNotEmpty() }.distinctUntilChanged().collect { scheduleReleaseCheck(this@App, it) } }
    }

    /** 앱 언어가 바뀌면 화면은 시스템이 다시 그리지만, 위젯과 알림은 직접 고쳐야 한다. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (Locale.getDefault() == language) return
        language = Locale.getDefault()
        graph.pronunciation.refreshScript()
        graph.notificationPlayer.onLanguageChanged()
        graph.widgetUpdater.onLanguageChanged()
        publishShortcuts(this)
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
    val copyRemover = CopyRemover(api, settings("copy_remover"))
    val phoneSession = PhoneSession(context)
    private val waker = SpotifyWaker(context, phoneSession)
    val playback = PlaybackRepository(scope, phoneSession, api, auth, waker, LastTrack(settings("last_track")))
    val pronunciation = PronunciationStore(JapaneseReader(), settings("reading_edits"), settings("reading")) {
        if (Locale.getDefault().language == Locale.KOREAN.language) ReadingScript.HANGUL else ReadingScript.ROMAJI
    }
    val libraryIndex = LibraryIndex(pronunciation)
    val karaoke = KaraokeBook(KaraokeSource(http), KaraokeMatcher(pronunciation::allReadings), settings("karaoke"))
    val resume = ResumeBook(settings("resume"))
    val searchHistory = SearchHistory(settings("search_history"))
    val sleepTimer = SleepTimer(context, settings("sleep_timer"), scope, playback)
    val library = LibraryOptions(settings("library"))
    val notificationPlayer =
        NotificationPlayer(context, scope, phoneSession, playback, pronunciation, settings("notification_player"), waker)
    val releases = ReleaseWatcher(settings("releases")) { artistId, group -> api.artistAlbums(artistId, 0, group).items.filterNotNull() }
    val updates = UpdateChecker(http, settings("updates"), BuildConfig.VERSION_NAME)
    val widgetUpdater = WidgetUpdater(context, scope, playback, pronunciation, auth, api, settings("widget"))
}
