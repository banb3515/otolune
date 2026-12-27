package app.otolune.playback

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import app.otolune.App
import app.otolune.Settings
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 정한 시간이 지나거나 곡이 끝나면 음악을 멈춘다. 앱이 꺼져 있어도 울리도록 시스템 알람에 맡긴다. */
class SleepTimer(
    private val context: Context,
    private val settings: Settings,
    private val scope: CoroutineScope,
    private val playback: PlaybackRepository,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val phoneVolume = PhoneVolume(context.getSystemService(AudioManager::class.java))
    private val finishing = Mutex()
    private val _state = MutableStateFlow(restored())
    private val _isFading = MutableStateFlow(settings[FADE] != OFF)

    /** 켜 둔 타이머. 꺼져 있으면 null 이다. */
    val state: StateFlow<SleepState?> = _state.asStateFlow()

    /** 멈추기 전에 소리를 서서히 줄일지. */
    val fadesOut: StateFlow<Boolean> = _isFading.asStateFlow()

    private fun restored(): SleepState? {
        val title = settings[TRACK]
        val stopsAt = settings[ENDS_AT]?.toLongOrNull()?.takeIf { it > System.currentTimeMillis() }
        return if (stopsAt == null && title == null) null else SleepState(stopsAt, title)
    }

    /** 휴대폰을 껐다 켜거나 앱을 새로 설치하면 알람이 사라져서 다시 건다. */
    fun start() {
        _state.value?.let(::schedule)
        scope.launch {
            // 소리를 줄이던 중에 앱이 꺼졌으면 음량이 작은 채로 남아 있다.
            settings[VOLUME]?.toIntOrNull()?.let { restorePhoneVolume(it) }
        }
        scope.launch { playback.state.collectLatest(::follow) }
    }

    fun set(minutes: Int) = save(SleepState(System.currentTimeMillis() + minutes * 60_000L))

    /** 지금 나오는 곡이 끝나면 멈춘다. */
    fun stopAfter(track: NowPlaying) = save(SleepState.ofTrack(track, SystemClock.elapsedRealtime(), System.currentTimeMillis()))

    fun cancel() = save(null)

    fun setFadesOut(isOn: Boolean) {
        settings.put(mapOf(FADE to if (isOn) null else OFF))
        _isFading.value = isOn
        _state.value?.let(::schedule)
    }

    private suspend fun follow(track: NowPlaying?) {
        val current = _state.value?.takeIf { it.endsWithTrack } ?: return
        val next = current.follow(track, SystemClock.elapsedRealtime(), System.currentTimeMillis())
        if (next == null) {
            save(null)
            // 멈추면 상태가 바뀌어 이 일이 취소되므로 따로 맡긴다.
            scope.launch { playback.pauseNow() }
            return
        }
        if (next == current) return
        // 곡이 바뀐 직후에는 이전 곡의 재생 위치가 섞여 온다. 곧 바른 값이 오면 이 기다림은 취소된다.
        delay(SETTLE_MS)
        if (_state.value == current) save(next)
    }

    /** 알람이 울리면 부른다. 소리를 줄이고 멈춘 뒤 음량을 되돌린다. */
    suspend fun finish() {
        // 소리를 줄이는 사이 곡을 되감으면 알람이 다시 울린다. 앞의 일이 음량을 돌려놓은 뒤에 이어서 한다.
        finishing.withLock {
            val armed = upToDate() ?: return
            val left = ((armed.stopsAt ?: return) - System.currentTimeMillis()).coerceAtLeast(0)
            val volume = if (_isFading.value) volume() else null
            val before = if (volume == null) null.also { delay(left) } else fade(volume, left.coerceAtMost(FADE_MS)) { _state.value == armed }
            // 기다리는 동안 타이머를 끄거나 바꿨으면 멈추지 않고 음량만 되돌린다.
            val isWanted = _state.value == armed
            var canGiveBack = true
            try {
                if (isWanted) {
                    save(null)
                    // 끝내 멈추지 못했으면 잠든 사이 다시 커지지 않게 작은 채로 둔다.
                    canGiveBack = playback.pauseNow()
                }
            } finally {
                if (volume != null && before != null && canGiveBack) withContext(NonCancellable) { giveBack(volume, before) }
            }
        }
    }

    /** 다른 기기에서 듣고 있으면 그사이 곡을 넘겼을 수 있어 다시 묻는다. 아직 멈출 때가 아니면 알람을 다시 걸고 null 이다. */
    private suspend fun upToDate(): SleepState? {
        val armed = _state.value ?: return null
        if (!armed.endsWithTrack) return armed
        playback.refreshOtherDevice()
        // 앱이 꺼져 있다가 알람으로 켜졌으면 재생 상태가 조금 늦게 온다.
        withTimeoutOrNull(STATE_WAIT_MS) { playback.state.first { it != null } }
        val current = _state.value ?: return null
        val next = current.follow(playback.state.value, SystemClock.elapsedRealtime(), System.currentTimeMillis())
        if (next == null) {
            save(null)
            playback.pauseNow()
            return null
        }
        if (next != current) save(next)
        val isSoon = next.stopsAt != null && next.stopsAt - System.currentTimeMillis() <= FADE_MS + SOON_MS
        return next.takeIf { isSoon }
    }

    private suspend fun volume(): Volume? = if (playback.isPlayingOnPhone) phoneVolume else playback.otherDeviceVolume()

    private suspend fun fade(volume: Volume, durationMs: Long, isWanted: () -> Boolean): Int? {
        if (volume === phoneVolume) settings.put(mapOf(VOLUME to phoneVolume.get()?.toString()))
        return fadeOut(volume, durationMs, isWanted).also { if (it == null) settings.put(mapOf(VOLUME to null)) }
    }

    private suspend fun giveBack(volume: Volume, level: Int) {
        // 멈추는 소리가 끝나기 전에 되돌리면 잠깐 크게 들린다.
        delay(QUIET_MS)
        if (volume === phoneVolume) return restorePhoneVolume(level)
        repeat(GIVE_BACK_TRIES) {
            try {
                return volume.set(level)
            } catch (e: IOException) {
                Log.w(TAG, "음량을 되돌리지 못했습니다: ${e.message}")
                delay(GIVE_BACK_RETRY_MS)
            }
        }
    }

    private suspend fun restorePhoneVolume(level: Int) {
        try {
            phoneVolume.set(level)
            settings.put(mapOf(VOLUME to null))
        } catch (e: IOException) {
            Log.w(TAG, "음량을 되돌리지 못해 앱을 다시 켤 때 되돌립니다.", e)
        }
    }

    private fun schedule(state: SleepState) {
        val stopsAt = state.stopsAt ?: return alarms.cancel(alarm())
        val rings = if (_isFading.value) stopsAt - FADE_MS else stopsAt
        // 정확한 알람을 막아 둔 휴대폰에서는 조금 늦더라도 멈추게 한다.
        if (alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, rings, alarm())
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, rings, alarm())
        }
    }

    private fun save(state: SleepState?) {
        settings.put(mapOf(ENDS_AT to state?.stopsAt?.toString(), TRACK to state?.trackTitle))
        _state.value = state
        if (state == null) alarms.cancel(alarm()) else schedule(state)
    }

    private fun alarm() =
        PendingIntent.getBroadcast(context, 0, Intent(context, SleepTimerReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        private const val TAG = "SleepTimer"
        private const val ENDS_AT = "ends_at"
        private const val TRACK = "track"
        private const val FADE = "fade"
        private const val OFF = "off"
        private const val VOLUME = "volume"
        const val FADE_MS = 15_000L
        private const val SOON_MS = 2_000L
        private const val SETTLE_MS = 1_000L
        private const val QUIET_MS = 600L
        private const val GIVE_BACK_TRIES = 3
        private const val GIVE_BACK_RETRY_MS = 2_000L
        private const val STATE_WAIT_MS = 3_000L
    }
}

class SleepTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = App.graph(context)
        val pending = goAsync()
        // 알림 접근 서비스가 붙기 전이라도 휴대폰의 재생 세션을 찾는다.
        graph.phoneSession.start()
        val finishing = graph.scope.launch { graph.sleepTimer.finish() }
        graph.scope.launch {
            // 응답을 기다리는 요청은 취소되지 않으므로, 기다리기만 그만두고 제때 끝낸다.
            withTimeoutOrNull(TIME_LIMIT_MS) { finishing.join() }
            pending.finish()
        }
    }

    private companion object {
        /** 시스템이 배경 리시버에 주는 60초 안에 끝낸다. */
        const val TIME_LIMIT_MS = 40_000L
    }
}
