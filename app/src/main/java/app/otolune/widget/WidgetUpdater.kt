package app.otolune.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.graphics.scale
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.compose
import app.otolune.Settings
import app.otolune.playback.NowPlaying
import app.otolune.playback.PlaybackRepository
import app.otolune.playback.looksSame
import app.otolune.reading.PronunciationStore
import app.otolune.screenIsOn
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.SpotifyAuth
import app.otolune.spotify.SpotifyJson
import app.otolune.ui.Night
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

@Serializable
data class UpNext(
    val title: String,
    val reading: String?,
    val artist: String,
    val uri: String? = null,
    val artUrl: String? = null,
)

/** 위젯이 그리는 전부. 앱이 종료돼도 마지막 곡을 보여 주도록 저장한다. */
@Serializable
data class WidgetState(
    val title: String = "",
    val reading: String? = null,
    val artist: String = "",
    val uri: String? = null,
    val isPlaying: Boolean = false,
    /** 로그인하지 않았거나 아직 모르면 null. */
    val isLiked: Boolean? = null,
    val shuffle: Boolean? = null,
    val repeat: String? = null,
    val tint: Int = Night.INK,
    val upNext: List<UpNext> = emptyList(),
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    /** positionMs 를 잰 시각. 부팅 후 흐른 시간(elapsedRealtime) 기준이다. */
    val measuredAt: Long = 0,
) {
    val isEmpty: Boolean get() = title.isEmpty()

    fun positionAt(now: Long): Long {
        val elapsed = if (isPlaying) (now - measuredAt).coerceAtLeast(0) else 0
        return (positionMs + elapsed).coerceIn(0, durationMs.coerceAtLeast(0))
    }
}

/** 곡이 바뀌는 순간에만 있다. 이전 표지 위로 새 표지가 밀려 들어온다. */
class Transition(val isForward: Boolean, val previousArt: Bitmap?)

/** 위젯에 지금 보이는 한 장면. 내용과 표지가 따로 바뀌어 중간 모습이 보이는 일을 막으려고 묶는다. */
data class WidgetFrame(
    val state: WidgetState,
    val art: Bitmap? = null,
    /** 바탕에 까는 흐린 표지. */
    val haze: Bitmap? = null,
    /** 다음 곡 표지. 주소로 찾는다. */
    val thumbnails: Map<String, Bitmap> = emptyMap(),
    val transition: Transition? = null,
    val language: String = Locale.getDefault().language,
)

/** 재생 상태가 바뀔 때마다 위젯에 쓸 내용을 만들어 저장하고 위젯을 다시 그린다. */
class WidgetUpdater(
    private val context: Context,
    private val scope: CoroutineScope,
    private val playback: PlaybackRepository,
    private val pronunciation: PronunciationStore,
    private val auth: SpotifyAuth,
    private val api: SpotifyApi,
    private val settings: Settings,
) {
    private data class Change(val track: NowPlaying, val isLiked: Boolean?) {
        val artKey: Any? get() = track.artUrl ?: track.art?.generationId

        /** 재생 위치만 바뀐 것은 위젯을 다시 그릴 이유가 아니다. */
        val key get() = listOf(track.title, track.artist, track.uri, track.isPlaying, artKey, isLiked, track.shuffle, track.repeat, jumpKey)

        /** 이어서 흐르는 동안은 거의 같고, 재생 위치를 옮기면 달라진다. */
        private val jumpKey: Long
            get() = (if (track.isPlaying) track.measuredAt - track.positionMs else track.positionMs) / JUMP_MS
    }

    private val widgets = AppWidgetManager.getInstance(context)
    private val widget = PlayerWidget()
    private val renderLock = Mutex()

    /** 저장해 둔 표지까지 읽었으면 끝난다. */
    private val restored = CompletableDeferred<Unit>()
    private val artFile = File(context.filesDir, "widget_art.png")
    private val power = context.getSystemService(PowerManager::class.java)
    private var state = restore()
    private var art: Bitmap? = null
    private var haze: Bitmap? = null
    private var thumbnails: Map<String, Bitmap> = emptyMap()
    private val _frame = MutableStateFlow(WidgetFrame(state))
    private var shownArtKey: Any? = null
    private var queuedFor: Any? = null

    val frame: StateFlow<WidgetFrame> = _frame.asStateFlow()

    /** 이전 곡 단추를 눌렀으면 바로 이어지는 전환은 반대쪽에서 들어온다. */
    private var wentBackAt = Long.MIN_VALUE / 2

    fun markGoingBack() {
        wentBackAt = SystemClock.elapsedRealtime()
    }

    fun start() {
        scope.launch { publishPreview() }
        scope.launch {
            screenIsOn(context).collectLatest { isOn -> if (isOn) playback.pollForWidget { hasWidgets() } }
        }
        scope.launch {
            playback.state.map { it != null && it.isPlaying && it.durationMs > 0 }.distinctUntilChanged().collectLatest { isRunning ->
                while (isRunning) {
                    delay(TICK_MS)
                    if (power.isInteractive && _frame.value.transition == null && hasProgressBar()) moveProgress()
                }
            }
        }
        scope.launch {
            art = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(artFile.path) }
            haze = withContext(Dispatchers.Default) { art?.let(::hazeOf) }
            _frame.value = WidgetFrame(state, art, haze)
            render()
            restored.complete(Unit)
            launch { if (loadThumbnails()) publish() }
            combine(playback.state, playback.liked, pronunciation.revision) { track, liked, revision ->
                track?.let { Change(it, liked[it.uri]) } to revision
            }.distinctUntilChangedBy { (change, revision) -> change?.key to revision }.collectLatest { (change, _) ->
                // 곡이 바뀔 때 제목·표지·재생 여부가 따로 도착해 잠깐 모았다가 한 번만 그린다.
                delay(DEBOUNCE_MS)
                if (change != null) show(change) else showPaused()
            }
        }
    }

    private suspend fun show(change: Change) {
        val track = change.track
        val before = state
        val isSameTrack = before.title == track.title && before.artist == track.artist
        // 표지까지 모아 한 번에 넘긴다. 오래 걸리면 글자부터 넘긴다.
        if (!isSameTrack) withTimeoutOrNull(ART_FIRST_MS) { updateArt(change) }
        val readings = readingsOf(listOf(track.title) + state.upNext.map { it.title })
        // 여기서부터 대입까지 멈추지 않아야 그사이 새로 받은 다음 곡 목록이 지워지지 않는다.
        state = state.copy(
            title = track.title,
            artist = track.artist,
            uri = track.uri,
            isPlaying = track.isPlaying,
            isLiked = change.isLiked,
            // 휴대폰 세션은 믹스·반복을 알려 주지 않는다. Web 에서 다시 받을 때까지 마지막 값을 쓴다.
            shuffle = track.shuffle ?: before.shuffle,
            repeat = track.repeat ?: before.repeat,
            durationMs = track.durationMs,
            positionMs = track.positionMs,
            measuredAt = track.measuredAt,
            // 목록에 있던 곡으로 넘어갔으면 그 뒤를 먼저 보여 주고, 새 목록은 아래에서 받는다.
            upNext = if (isSameTrack) state.upNext else state.upNext.dropWhile { it.title != track.title }.drop(1),
        ).withReadings(readings)
        if (isSameTrack || before.isEmpty) publish() else publishTransition()

        if (updateArt(change)) publish()
        val queueKey = listOf(track.title, state.shuffle, state.repeat)
        if (queuedFor != queueKey && auth.isLoggedIn.value && hasWidgets()) {
            if (track.shuffle == null) playback.refreshInBackground()
            if (showQueue()) queuedFor = queueKey
        }
        if (change.artKey == null && !isSameTrack) {
            // 표지가 조금 늦게 오는 일이 많다. 그사이 새 상태가 오면 여기서 취소된다.
            delay(ART_WAIT_MS)
            shownArtKey = null
            if (setArt(null)) publish()
        }
    }

    /** 표지가 달라졌으면 true. */
    private suspend fun updateArt(change: Change): Boolean {
        if (change.artKey == null || change.artKey == shownArtKey) return false
        // 받지 못했으면 기록하지 않아 다음 변화 때 다시 받는다.
        val next = fetchArt(change.track) ?: return false
        val isChanged = setArt(next)
        // 바꾸다가 취소되면 다음에 다시 하도록 끝난 뒤에 적는다.
        shownArtKey = change.artKey
        return isChanged
    }

    fun onLanguageChanged() {
        scope.launch {
            publish()
            publishPreview()
        }
    }

    /** 새로 고침 단추를 눌렀을 때. */
    suspend fun reloadQueue() {
        if (auth.isLoggedIn.value) showQueue()
    }

    private suspend fun showQueue(): Boolean {
        val queue = loadQueue() ?: return false
        state = state.copy(upNext = queue)
        loadThumbnails()
        publish()
        return true
    }

    /** 목록에 있는 표지만 들고 있는다. 새로 받은 것이 있으면 true. */
    private suspend fun loadThumbnails(): Boolean = coroutineScope {
        val before = thumbnails
        val urls = state.upNext.mapNotNull { it.artUrl }.distinct()
        val loaded = urls.map { url -> async { (before[url] ?: loadImage(url, THUMBNAIL_PX))?.let { url to it } } }
        thumbnails = loaded.awaitAll().filterNotNull().toMap()
        thumbnails.keys != before.keys
    }

    private suspend fun loadImage(url: String, px: Int): Bitmap? = withContext(Dispatchers.IO) {
        val request = ImageRequest.Builder(context).data(url).size(px).allowHardware(false).build()
        SingletonImageLoader.get(context).execute(request).image?.toBitmap()
    }

    private suspend fun showPaused() {
        val readings = readingsOf(listOf(state.title) + state.upNext.map { it.title })
        // state 에는 재생을 시작한 자리만 있다. 화면에 마지막으로 보인 자리에 멈춘다.
        val next = state.copy(isPlaying = false, positionMs = _frame.value.state.positionMs).withReadings(readings)
        if (next == state) return
        state = next
        publish()
    }

    private suspend fun readingsOf(titles: List<String>): Map<String, String?> =
        titles.distinct().associateWith { pronunciation.reading(it) }

    private fun WidgetState.withReadings(readings: Map<String, String?>) = copy(
        reading = readings[title],
        upNext = upNext.map { if (it.title in readings) it.copy(reading = readings[it.title]) else it },
    )

    /** 위젯 고르는 화면에 실제 모습을 보여 준다. 시스템이 횟수를 제한해 앱이 새로 설치됐을 때만 만든다. */
    private suspend fun publishPreview() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val installedAt = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        val key = "$installedAt ${Locale.getDefault().language}"
        if (settings[PREVIEW] == key) return
        val result = GlanceAppWidgetManager(context).setWidgetPreviews(PlayerWidgetReceiver::class)
        if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) settings.put(mapOf(PREVIEW to key))
    }

    private suspend fun publish(transition: Transition? = null) {
        settings.put(mapOf(STATE to SpotifyJson.encodeToString(state)))
        _frame.value = WidgetFrame(state, art, haze, thumbnails, transition)
        render()
    }

    private suspend fun publishTransition() {
        // 이전 곡을 눌러도 처음으로만 돌아가는 일이 있어, 오래된 표시는 무시한다.
        val isForward = SystemClock.elapsedRealtime() - wentBackAt > GOING_BACK_MS
        val transition = Transition(isForward, previousArt = _frame.value.art)
        wentBackAt = Long.MIN_VALUE / 2
        try {
            publish(transition)
            // 위젯을 다시 그리면 전환이 처음부터 다시 돌아서, 끝날 때까지 다음 변경을 미룬다.
            delay(TRANSITION_MS)
        } finally {
            _frame.value = _frame.value.copy(transition = null)
            render()
        }
    }

    /** 재생 막대만 앞으로 옮긴다. 저장할 만한 변화가 아니라 화면만 바꾼다. */
    private suspend fun moveProgress() {
        val now = SystemClock.elapsedRealtime()
        val shown = _frame.value
        _frame.value = shown.copy(state = shown.state.copy(positionMs = shown.state.positionAt(now), measuredAt = now))
        render()
    }

    private suspend fun hasProgressBar(): Boolean {
        val manager = GlanceAppWidgetManager(context)
        return try {
            widgetIds().any { id -> manager.getAppWidgetSizes(manager.getGlanceIdBy(id)).any(::showsProgress) }
        } catch (e: IllegalArgumentException) {
            Log.i(TAG, "그사이 위젯이 지워졌습니다: ${e.message}")
            false
        }
    }

    /** 위젯을 새로 놓았거나 크기를 바꿨을 때. */
    suspend fun redraw() {
        restored.await()
        render()
    }

    /**
     * 지금 장면으로 위젯을 그린다.
     *
     * Glance 의 update 는 그리는 일을 WorkManager 에 맡긴다. 삼성 휴대폰은 앱을 열 때마다 그 작업을 끊고,
     * 끊길 때마다 재시도가 30초, 1분, … 8분으로 밀려 위젯이 멈춘다. 그래서 여기서 바로 그려 넘긴다.
     */
    private suspend fun render() = withContext(NonCancellable) {
        renderLock.withLock { widgetIds().forEach { render(it) } }
    }

    private suspend fun render(id: Int) {
        try {
            val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(id)
            val views = withTimeoutOrNull(RENDER_LIMIT_MS) { widget.compose(context, glanceId, widgets.getAppWidgetOptions(id)) }
            if (views == null) Log.w(TAG, "위젯을 제때 그리지 못했습니다.") else widgets.updateAppWidget(id, views)
        } catch (e: Exception) {
            // 하나를 그리지 못해도(그사이 지워진 위젯 등) 다음 변화 때 다시 그린다.
            Log.w(TAG, "위젯을 그리지 못했습니다.", e)
        }
    }

    private fun widgetIds(): IntArray = widgets.getAppWidgetIds(ComponentName(context, PlayerWidgetReceiver::class.java))

    private suspend fun fetchArt(track: NowPlaying): Bitmap? = withContext(Dispatchers.IO) {
        val source = track.art ?: track.artUrl?.let { loadImage(it, ART_PX) }
        source?.let { it.scale(ART_PX, ART_PX * it.height / it.width.coerceAtLeast(1)) }
    }

    /** 표지가 정말 달라졌을 때만 바꾸고 true 를 돌려준다. */
    private suspend fun setArt(next: Bitmap?): Boolean {
        val current = art
        val isSame = if (next == null || current == null) next == current else withContext(Dispatchers.Default) { next.looksSame(current) }
        if (isSame) return false
        val (tint, nextHaze) = withContext(Dispatchers.Default) { (next?.let(Night::tintOf) ?: Night.INK) to next?.let(::hazeOf) }
        state = state.copy(tint = tint)
        art = next
        haze = nextHaze
        withContext(Dispatchers.IO) {
            if (next == null) {
                artFile.delete()
            } else {
                artFile.outputStream().use { next.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        return true
    }

    /** 가져오지 못하면 null 이다. */
    private suspend fun loadQueue(): List<UpNext>? = try {
        api.queue().take(UP_NEXT_COUNT).map {
            UpNext(it.name, pronunciation.reading(it.name), it.artistNames, it.uri, it.thumbnail)
        }
    } catch (e: IOException) {
        Log.w(TAG, "다음 곡을 가져오지 못했습니다: ${e.message}")
        null
    }

    private fun hasWidgets(): Boolean = widgetIds().isNotEmpty()

    private fun restore(): WidgetState = try {
        settings[STATE]?.let { SpotifyJson.decodeFromString<WidgetState>(it).copy(isPlaying = false) }
    } catch (e: SerializationException) {
        Log.w(TAG, "저장된 위젯 상태를 읽지 못해 비웁니다.", e)
        null
    } ?: WidgetState()

    private companion object {
        const val TAG = "WidgetUpdater"
        const val STATE = "state"
        const val ART_WAIT_MS = 1_500L
        const val PREVIEW = "preview"
        const val DEBOUNCE_MS = 200L

        /** 곡이 바뀔 때 표지를 기다리는 한도. */
        const val ART_FIRST_MS = 700L

        /** widget_in_*.xml 의 420ms 에 위젯이 전달되는 시간을 더했다. */
        const val TRANSITION_MS = 800L
        const val RENDER_LIMIT_MS = 5_000L
        const val TICK_MS = 5_000L

        /** 이만큼 어긋나면 재생 위치를 옮긴 것으로 본다. */
        const val GOING_BACK_MS = 3_000L
        const val JUMP_MS = 3_000L
        const val ART_PX = 480
        const val THUMBNAIL_PX = 120
        const val UP_NEXT_COUNT = 8
    }
}
