package app.otolune.playback

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.otolune.App
import app.otolune.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 정한 시간이 지나면 음악을 멈춘다. 앱이 꺼져 있어도 울리도록 시스템 알람에 맡긴다. */
class SleepTimer(private val context: Context, private val settings: Settings) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val _endsAt = MutableStateFlow(settings[ENDS_AT]?.toLongOrNull()?.takeIf { it > System.currentTimeMillis() })

    /** 멈출 시각(epoch ms). 꺼져 있으면 null 이다. */
    val endsAt: StateFlow<Long?> = _endsAt.asStateFlow()

    /** 휴대폰을 껐다 켜거나 앱을 새로 설치하면 알람이 사라져서 다시 건다. */
    fun start() {
        _endsAt.value?.let(::schedule)
    }

    fun set(minutes: Int) {
        val endsAt = System.currentTimeMillis() + minutes * 60_000L
        save(endsAt)
        schedule(endsAt)
    }

    fun cancel() {
        alarms.cancel(alarm())
        save(null)
    }

    fun onFinished() = save(null)

    private fun schedule(endsAt: Long) {
        // 정확한 알람을 막아 둔 휴대폰에서는 조금 늦더라도 멈추게 한다.
        if (alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, alarm())
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, alarm())
        }
    }

    private fun save(endsAt: Long?) {
        settings.put(mapOf(ENDS_AT to endsAt?.toString()))
        _endsAt.value = endsAt
    }

    private fun alarm() =
        PendingIntent.getBroadcast(context, 0, Intent(context, SleepTimerReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)

    private companion object {
        const val ENDS_AT = "ends_at"
    }
}

class SleepTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = App.graph(context)
        val pending = goAsync()
        graph.sleepTimer.onFinished()
        // 알림 접근 서비스가 붙기 전이라도 휴대폰의 재생 세션을 찾는다.
        graph.phoneSession.start()
        val pausing = graph.scope.launch { graph.playback.pauseNow() }
        graph.scope.launch {
            // 응답을 기다리는 요청은 취소되지 않으므로, 기다리기만 그만두고 제때 끝낸다.
            withTimeoutOrNull(TIME_LIMIT_MS) { pausing.join() }
            pending.finish()
        }
    }

    private companion object {
        /** 시스템이 리시버에 주는 10초 안에 끝낸다. */
        const val TIME_LIMIT_MS = 9_000L
    }
}
