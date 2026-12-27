package app.otolune.playback

import android.media.AudioManager
import android.util.Log
import app.otolune.spotify.SpotifyApi
import java.io.IOException
import kotlinx.coroutines.delay

/** 음량을 읽고 바꿀 수 있는 곳. 읽을 수 없으면 null 이다. */
interface Volume {
    suspend fun get(): Int?
    suspend fun set(level: Int)
}

/** 휴대폰의 미디어 음량. */
class PhoneVolume(private val audio: AudioManager) : Volume {
    override suspend fun get(): Int? =
        if (audio.isVolumeFixed) null else audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    override suspend fun set(level: Int) = try {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
    } catch (e: SecurityException) {
        // 방해 금지 설정에 따라 막는 휴대폰이 있다.
        throw IOException("음량을 바꿀 수 없습니다.", e)
    }
}

/** PC·스피커의 음량. 바꾼 값이 늦게 돌아와서 마지막으로 보낸 값을 지금 값으로 본다. */
class WebVolume(private val api: SpotifyApi, private val deviceId: String?, private var level: Int) : Volume {
    override suspend fun get(): Int = level

    override suspend fun set(level: Int) {
        api.setVolume(level, deviceId)
        this.level = level
    }
}

private const val MAX_STEPS = 12

/**
 * 정한 시간에 걸쳐 음량을 0 까지 줄이고, 되돌려야 할 음량을 돌려준다. 되돌리는 일은 부른 쪽이 한다.
 * 줄이는 동안 사용자가 음량을 직접 바꾸면 그 뒤로는 건드리지 않고 null 을 돌려준다.
 * isWanted 가 false 가 되면(타이머를 껐을 때) 기다리지 않고 끝낸다. 중간에 한 번 실패해도 계속 줄인다.
 */
suspend fun fadeOut(volume: Volume, durationMs: Long, isWanted: () -> Boolean): Int? {
    val start = volume.get()?.takeIf { it > 0 }
    if (start == null) {
        delay(durationMs)
        return null
    }
    val steps = minOf(MAX_STEPS, start)
    var last: Int = start
    var isTouched = false
    for (step in 1..steps) {
        delay(durationMs / steps)
        if (volume.get() != last) isTouched = true
        if (!isWanted()) break
        if (isTouched) continue
        val level = start * (steps - step) / steps
        try {
            volume.set(level)
            last = level
        } catch (e: IOException) {
            Log.w("VolumeFade", "음량을 줄이지 못했습니다: ${e.message}")
        }
    }
    return if (isTouched) null else start
}
