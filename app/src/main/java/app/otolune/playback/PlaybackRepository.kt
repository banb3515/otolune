package app.otolune.playback

import android.media.session.MediaController
import android.os.SystemClock
import android.util.Log
import app.otolune.Message
import app.otolune.R
import app.otolune.UserException
import app.otolune.spotify.Device
import app.otolune.spotify.PlaybackResponse
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.SpotifyAuth
import app.otolune.spotify.SpotifyException
import app.otolune.spotify.Track
import app.otolune.userMessage
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 화면에 띄울 안내. needsSpotify 면 Spotify 앱을 여는 버튼을 함께 보여 준다. */
data class Notice(val message: Message, val needsSpotify: Boolean = false, val isBrief: Boolean = false)

/** 휴대폰 세션과 Web API 를 합쳐 하나의 재생 상태로 만들고, 조작을 알맞은 쪽으로 보낸다. */
class PlaybackRepository(
    private val scope: CoroutineScope,
    private val phone: PhoneSession,
    private val api: SpotifyApi,
    private val auth: SpotifyAuth,
    private val waker: SpotifyWaker,
    private val last: LastTrack,
) {
    private val phonePlayer = PhonePlayer(api, waker)
    private var isAppVisible = false

    /** 가장 최근에 고른 곡을 트는 작업. */
    private var playJob: Job? = null
    private val refreshLock = Mutex()
    private val likeLock = Mutex()
    private val web = MutableStateFlow<NowPlaying?>(null)
    private val _liked = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val state: StateFlow<NowPlaying?> =
        combine(phone.state, phone.isListening, web) { phoneState, isListening, webState ->
            val real = if (isListening) NowPlaying.withoutGhost(webState, phoneState, waker.deviceName, phone.last) else webState
            NowPlaying.choose(phoneState, real, SystemClock.elapsedRealtime())
        }.stateIn(scope, SharingStarted.Eagerly, null)

    /** 화면에 보여 줄 곡. 아무 데서도 재생하지 않으면 마지막 곡을 멈춘 모습으로 남긴다. */
    val shown: StateFlow<NowPlaying?> = last.track

    private val _place = MutableStateFlow<PlayPlace?>(null)

    /** 이 앱에서 다음 곡에 넣은 곡들. */
    private val queued = MutableStateFlow<Set<String>>(emptySet())

    /** 마지막으로 확인한 곡과 그 곡이 든 목록. 휴대폰 세션은 목록을 알려 주지 않아 Web API 로만 안다. */
    val place: StateFlow<PlayPlace?> = _place.asStateFlow()

    /** 곡 URI → 좋아요 여부. 아직 모르는 곡은 없다. */
    val liked: StateFlow<Map<String, Boolean>> = _liked.asStateFlow()
    val notices: SharedFlow<Notice> = _notices.asSharedFlow()

    init {
        scope.launch {
            // 앱을 막 켰을 때의 null 은 아직 모른다는 뜻이라, 저장해 둔 곡이 그대로 남는다.
            state.collect { last.follow(it, SystemClock.elapsedRealtime()) }
        }
        scope.launch {
            combine(state.map { it?.uri }.distinctUntilChanged(), auth.isLoggedIn) { uri, isLoggedIn ->
                uri.takeIf { isLoggedIn }
            }.collectLatest { uri ->
                if (uri == null) return@collectLatest
                quietly { loadLiked(listOf(uri)) }
                if (uri in _liked.value) return@collectLatest
                delay(LIKED_RETRY_MS)
                quietly { loadLiked(listOf(uri)) }
            }
        }
        // 앱을 닫고 들어도 듣던 자리를 알 수 있게, 곡이 바뀌면 한 번 묻는다.
        scope.launch {
            state.map { it?.uri?.takeIf { _ -> it.isPlaying } }.distinctUntilChanged().collectLatest { uri ->
                if (uri == null) return@collectLatest
                // 같은 곡을 다른 목록에서 다시 틀 수 있으므로 앞 곡의 장소는 남겨 두지 않는다.
                if (_place.value?.trackUri != uri) moveTo(null)
                delay(PLACE_DELAY_MS)
                if (_place.value?.trackUri != uri) quietly { refresh() }
            }
        }
        scope.launch {
            auth.isLoggedIn.collect { isLoggedIn ->
                if (!isLoggedIn) {
                    web.value = null
                    if (phone.state.value == null) last.clear()
                    _place.value = null
                    _liked.value = emptyMap()
                }
            }
        }
    }

    /** 앱 화면이 보이는 동안만 부른다. 휴대폰 세션이 살아 있으면 곡 변화는 그쪽이 알려 주므로 드물게 묻는다. */
    suspend fun pollWhileVisible() {
        isAppVisible = true
        try {
            while (true) {
                quietly { refresh() }
                delay(if (phone.state.value?.isPlaying == true) SLOW_POLL_MS else FAST_POLL_MS)
            }
        } finally {
            isAppVisible = false
        }
    }

    /**
     * 앱을 닫아도 위젯이 PC 같은 다른 기기의 재생 상태를 따라가게 한다. 화면이 켜져 있는 동안만 부른다.
     * 휴대폰에서 재생 중이면 세션이 바로 알려 주고, 앱 화면이 보이면 그쪽이 묻고 있으므로 쉰다.
     */
    suspend fun pollForWidget(hasWidgets: suspend () -> Boolean) {
        while (true) {
            if (!isAppVisible && phone.state.value?.isPlaying != true && hasWidgets()) quietly { refresh() }
            delay(NowPlaying.widgetPollDelay(web.value, SystemClock.elapsedRealtime()))
        }
    }

    suspend fun refresh() {
        if (!auth.isLoggedIn.value) return
        refreshLock.withLock {
            val before = web.value
            val askedAt = SystemClock.elapsedRealtime()
            val response = api.playback()
            // 묻는 사이에 조작했거나 로그아웃했으면 이 응답은 이미 옛 상태다.
            web.update { if (it !== before || !auth.isLoggedIn.value) it else NowPlaying.fromWeb(response, askedAt) }
            if (auth.isLoggedIn.value) moveTo(placeOf(response))
        }
    }

    private fun moveTo(place: PlayPlace?) {
        val left = _place.value?.trackUri
        if (left != null && left != place?.trackUri) queued.update { it - left }
        _place.value = place
    }

    /** 다음 곡에 넣어 둔 곡이 나오는 동안에도 Spotify 는 원래 듣던 목록을 알려 준다. 그런 곡은 목록에 든 곡으로 보지 않는다. */
    private fun placeOf(response: PlaybackResponse?): PlayPlace? = response?.item?.let { track ->
        val isInContext = !track.isLocal && track.uri !in queued.value
        PlayPlace(track.uri, response.context?.takeIf { isInContext && it.type in SEEKABLE_CONTEXTS }?.uri)
    }

    fun refreshInBackground() {
        scope.launch { quietly { refresh() } }
    }

    suspend fun loadLiked(uris: List<String>) {
        val unknown = uris.filter { it.startsWith("spotify:track:") && it !in _liked.value }
        if (unknown.isEmpty()) return
        val found = api.areLiked(unknown)
        // 묻는 사이에 하트를 눌렀으면 누른 쪽이 맞다.
        _liked.update { found + it }
    }

    fun markLiked(uris: List<String>) = _liked.update { known -> known + uris.associateWith { true } }

    suspend fun toggleLike(uri: String) = reporting {
        val before = _liked.value[uri]
        val next = before != true
        _liked.update { it + (uri to next) }
        // 빠르게 두 번 누르면 요청이 뒤바뀌어 도착할 수 있어 하나씩 보낸다.
        likeLock.withLock {
            if (_liked.value[uri] != next) return@withLock
            try {
                api.setLiked(uri, next)
            } catch (e: IOException) {
                _liked.update {
                    when {
                        it[uri] != next -> it
                        before == null -> it - uri
                        else -> it + (uri to before)
                    }
                }
                throw e
            }
        }
    }

    /** 화면에 보이는 것과 반대로 바꾼다. 재생할 기기가 없으면 이 휴대폰의 Spotify 를 깨워 이어 재생한다. */
    suspend fun togglePlay() {
        val shouldPlay = state.value?.isPlaying != true
        control(
            wakes = false,
            onPhone = { if (shouldPlay) it.play() else it.pause() },
            onWeb = {
                // 앱이 막 켜졌거나 오래 쉬었으면 들고 있는 상태가 옛것일 수 있다.
                val current = if (auth.isLoggedIn.value) api.playback() else null
                if (phonePlayer.isPlaying(current) != shouldPlay) setPlaying(current, shouldPlay)
            },
        )
    }

    private suspend fun setPlaying(current: PlaybackResponse?, shouldPlay: Boolean) {
        if (!shouldPlay) {
            api.pause()
        } else if (!phonePlayer.resume(current, onWaking = { announce(Message(R.string.waking_spotify)) })) {
            throw noDevice()
        }
        web.update {
            val now = SystemClock.elapsedRealtime()
            it?.copy(isPlaying = shouldPlay, positionMs = it.positionAt(now), measuredAt = now)
        }
    }

    /** 타이머가 끝났을 때 멈춘다. 휴대폰에서 재생 중이면 네트워크가 느리거나 끊겨도 바로 멈춘다. 멈추지 못했으면 false 다. */
    suspend fun pauseNow(): Boolean {
        val controls = phone.controls
        if (controls != null && phone.state.value?.isPlaying == true) {
            controls.pause()
            return true
        }
        if (!auth.isLoggedIn.value) return false
        // 절전에서 막 깨어나면 네트워크가 늦게 붙는다.
        repeat(PAUSE_TRIES) {
            try {
                if (phonePlayer.isPlaying(api.playback())) api.pause()
                quietly { refresh() }
                return true
            } catch (e: IOException) {
                Log.w(TAG, "타이머로 멈추지 못해 다시 시도합니다: ${e.message}")
                delay(PAUSE_RETRY_MS)
            }
        }
        return false
    }

    val isPlayingOnPhone: Boolean get() = phone.state.value?.isPlaying == true

    /** 지금 재생 중인 PC·스피커의 음량. 바꿀 수 없는 기기면 null 이다. */
    fun otherDeviceVolume(): Volume? = state.value?.takeIf { it.source == Source.WEB && it.isPlaying }?.let { current ->
        current.deviceVolume?.let { WebVolume(api, current.deviceId, it) }
    }

    /** 휴대폰에서 듣는 중이면 이미 최신이라 묻지 않는다. */
    suspend fun refreshOtherDevice() {
        if (!isPlayingOnPhone) quietly { refresh() }
    }

    suspend fun setVolume(device: Device, percent: Int) = reporting {
        api.setVolume(percent, device.id)
        web.update { if (it?.deviceId == device.id) it?.copy(deviceVolume = percent) else it }
    }

    suspend fun next() = control(onPhone = { it.skipToNext() }, onWeb = { api.next() })

    suspend fun previous() = control(onPhone = { it.skipToPrevious() }, onWeb = { api.previous() })

    /** previous 는 곡이 조금 지났으면 처음으로만 돌아간다. 이것은 언제나 앞 곡으로 간다. */
    suspend fun previousTrack() = control(
        onPhone = {
            it.seekTo(0)
            it.skipToPrevious()
        },
        onWeb = { api.previous() },
    )

    suspend fun seek(positionMs: Long) = control(
        onPhone = { it.seekTo(positionMs) },
        onWeb = {
            api.seek(positionMs)
            web.update { it?.copy(positionMs = positionMs, measuredAt = SystemClock.elapsedRealtime()) }
        },
    )

    suspend fun toggleShuffle() = reporting {
        if (state.value?.shuffle == null) refresh()
        val next = state.value?.shuffle != true
        api.setShuffle(next)
        web.update { it?.copy(shuffle = next) }
    }

    suspend fun cycleRepeat() = reporting {
        if (state.value?.repeat == null) refresh()
        val next = when (state.value?.repeat) {
            "off", null -> "context"
            "context" -> "track"
            else -> "off"
        }
        api.setRepeat(next)
        web.update { it?.copy(repeat = next) }
    }

    /** 앱 아이콘의 바로가기에서 쓴다. */
    suspend fun playLiked() = reporting {
        if (!auth.isLoggedIn.value) throw UserException(Message(R.string.error_login_required))
        val tracks = api.likedTracks(0).items.mapNotNull { it?.track }
        if (tracks.isEmpty()) throw UserException(Message(R.string.collection_empty))
        play(tracks, 0, contextUri = null)
    }

    /** contextUri 가 있으면 그 플레이리스트 안에서, 없으면 넘긴 곡 목록을 차례로 재생한다. */
    suspend fun play(tracks: List<Track>, index: Int, contextUri: String?, shuffle: Boolean? = null) = reporting {
        val playable = tracks.drop(index).filterNot { it.isLocal }.map { it.uri }
        if (playable.isEmpty()) throw UserException(Message(R.string.error_track))
        onPhoneUnlessElsewhere { device ->
            if (contextUri != null) {
                api.playInContext(contextUri, playable.first(), device)
            } else {
                api.playTracks(playable, device)
            }
        }
        if (shuffle != null) api.setShuffle(shuffle)
        delay(SETTLE_MS)
        refresh()
    }

    /** 듣던 자리부터 튼다. 그 곡이 이제 목록에 없으면 false 다. */
    suspend fun resume(point: ResumePoint): Boolean = try {
        reporting {
            onPhoneUnlessElsewhere { device ->
                try {
                    api.playInContext(point.contextUri, point.trackUri, device, point.positionMs)
                } catch (e: SpotifyException) {
                    // 요청 한도나 서버 오류로 듣던 자리를 잊지 않게, 곡을 찾지 못한 응답만 가린다.
                    if (e.reason == SpotifyApi.NO_ACTIVE_DEVICE || e.status !in GONE_STATUSES) throw e
                    throw GoneException()
                }
            }
            delay(SETTLE_MS)
            refresh()
        }
        true
    } catch (_: GoneException) {
        false
    }

    /** 다음 곡 목록의 한 곡으로 바로 넘어간다. 듣던 플레이리스트·앨범이 있으면 그 안에서 이어진다. */
    suspend fun playUpNext(uri: String) = reporting {
        val context = api.playback()?.context?.takeIf { it.type in SEEKABLE_CONTEXTS }
        val rest = api.queue().map { it.uri }.dropWhile { it != uri }.ifEmpty { listOf(uri) }
        onPhoneUnlessElsewhere { device ->
            if (context == null || !playedInContext(context.uri, uri, device)) api.playTracks(rest, device)
        }
        delay(SETTLE_MS)
        refresh()
    }

    /** 직접 대기열에 넣은 곡은 플레이리스트 안에 없어 거절된다. 그때는 false 다. */
    private suspend fun playedInContext(contextUri: String, uri: String, device: String?): Boolean = try {
        api.playInContext(contextUri, uri, device)
        true
    } catch (e: SpotifyException) {
        if (e.reason == SpotifyApi.NO_ACTIVE_DEVICE) throw e
        Log.i(TAG, "목록 안에서 재생하지 못해 남은 곡만 이어 재생합니다: ${e.message}")
        false
    }

    suspend fun devices(): List<Device> = api.devices()

    suspend fun transferTo(device: Device) = reporting {
        api.transfer(device.id ?: throw UserException(Message(R.string.error_device)))
        delay(SETTLE_MS)
        refresh()
    }

    suspend fun queue(): List<Track> = api.queue()

    suspend fun addToQueue(track: Track) = reporting {
        onSomeDevice { device -> api.addToQueue(track.uri, device) }
        queued.update { it + track.uri }
        announce(Message(R.string.queue_added, track.name))
    }

    /** 사용자가 시킨 일이 끝났음을 짧게 알린다. */
    fun announce(message: Message) {
        _notices.tryEmit(Notice(message, isBrief = true))
    }

    fun notify(error: IOException) {
        Log.w(TAG, "Spotify 요청 실패", error)
        val needsSpotify = (error as? SpotifyException)?.reason == SpotifyApi.NO_ACTIVE_DEVICE
        _notices.tryEmit(Notice(error.userMessage(), needsSpotify))
    }

    private fun noDevice() =
        SpotifyException(SpotifyApi.HTTP_NOT_FOUND, SpotifyApi.NO_ACTIVE_DEVICE, Message(R.string.error_no_device))

    /** 고른 곡을 튼다. 다른 기기에서 듣는 중이 아니면 이 휴대폰의 Spotify 를 깨워서라도 휴대폰에서 튼다. */
    private suspend fun onPhoneUnlessElsewhere(command: suspend (String?) -> Unit) {
        // 깨우는 동안 다른 곡을 누르면 나중에 누른 곡만 튼다.
        val mine = currentCoroutineContext().job
        val before = playJob
        playJob = mine
        if (before != mine) before?.cancelAndJoin()
        val isPlayed = phonePlayer.play(
            canOpen = { isAppVisible },
            onWaking = { announce(Message(R.string.waking_spotify)) },
            command = command,
        )
        if (!isPlayed) throw noDevice()
    }

    /** 재생 중인 기기가 없어 거절되면, 켜져 있는 기기를 골라 한 번 더 시도한다. */
    private suspend fun onSomeDevice(command: suspend (String?) -> Unit) {
        try {
            command(null)
        } catch (e: SpotifyException) {
            if (e.status != SpotifyApi.HTTP_NOT_FOUND) throw e
            val target = usableDevice() ?: throw noDevice()
            command(target.id)
        }
    }

    private suspend fun usableDevice(): Device? {
        val usable = api.devices().filter { it.id != null && !it.isRestricted }
        return usable.firstOrNull { it.type == "Smartphone" } ?: usable.firstOrNull()
    }

    /** wakes 면 아무 데서도 재생할 수 없을 때 이 휴대폰의 Spotify 를 깨운 뒤 조작한다. */
    private suspend fun control(
        wakes: Boolean = true,
        onPhone: (MediaController.TransportControls) -> Unit,
        onWeb: suspend () -> Unit,
    ) = reporting {
        if (wakes && isNothingOn()) {
            announce(Message(R.string.waking_spotify))
            if (!waker.wake()) throw noDevice()
        }
        val controls = phone.controls
        if (controls != null && state.value?.source != Source.WEB) {
            onPhone(controls)
        } else {
            onWeb()
            delay(SETTLE_MS)
            refresh()
        }
    }

    /** 휴대폰의 Spotify 가 꺼졌고 다른 기기에서도 듣고 있지 않다. */
    private fun isNothingOn(): Boolean =
        waker.isAwake == false && state.value.let { it == null || it.deviceName == waker.deviceName }

    private suspend fun reporting(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: IOException) {
            notify(e)
        }
    }

    /** 사용자가 시키지 않은 조회라서 실패해도 화면에 띄우지 않고 기록만 남긴다. */
    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: IOException) {
            Log.w(TAG, "배경 조회 실패: ${e.message}")
        }
    }

    /** 듣던 곡이 이제 목록에 없다. */
    private class GoneException : Exception()

    private companion object {
        val GONE_STATUSES = setOf(400, SpotifyApi.HTTP_NOT_FOUND)
        const val PLACE_DELAY_MS = 3_000L
        const val LIKED_RETRY_MS = 5_000L
        const val PAUSE_TRIES = 3
        const val PAUSE_RETRY_MS = 2_000L
        const val TAG = "Playback"

        /** 안에서 곡을 골라 재생할 수 있는 종류. */
        val SEEKABLE_CONTEXTS = setOf("playlist", "album")
        const val FAST_POLL_MS = 5_000L
        const val SLOW_POLL_MS = 20_000L

        /** 명령 직후에는 Spotify 가 아직 이전 상태를 돌려준다. */
        const val SETTLE_MS = 600L
    }
}
