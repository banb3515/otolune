package app.otolune.playback

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import app.otolune.App

/**
 * 알림창 플레이어가 떠 있는 동안 앱이 멈추지 않게 한다.
 * 갤럭시는 화면에 없는 앱을 몇 초 만에 얼려, 곡이 바뀌어도 플레이어가 옛 모습으로 남고 Spotify 것이 앞에 나온다.
 */
class PlayerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val player = App.graph(this).notificationPlayer
        // 시작을 부탁했으면 그사이 숨겼더라도 한 번은 알림을 걸어야 앱이 꺼지지 않는다.
        try {
            startForeground(NotificationPlayer.ID, player.latest(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            player.attach(this)
        } catch (e: IllegalStateException) {
            Log.w("PlayerService", "플레이어 서비스를 유지할 수 없습니다.", e)
            player.detach(this)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        App.graph(this).notificationPlayer.detach(this)
        super.onDestroy()
    }
}
