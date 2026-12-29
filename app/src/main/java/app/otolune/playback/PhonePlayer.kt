package app.otolune.playback

import app.otolune.spotify.Device
import app.otolune.spotify.PlaybackResponse
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.SpotifyException
import kotlinx.coroutines.delay

/** 이 휴대폰에 깔린 Spotify 앱. */
interface LocalSpotify {
    /** Spotify Connect 목록에 나오는 이 휴대폰의 이름. */
    val deviceName: String?

    /** 켜져 있는지. 알림 접근 권한이 없어 알 수 없으면 null 이다. */
    val isAwake: Boolean?
    val isPlaying: Boolean

    /** 재생될 때까지 잠깐 기다린다. 끝내 재생되지 않으면 false, 알 수 없으면 null 이다. */
    suspend fun awaitPlaying(): Boolean?

    /** 듣던 곡을 이어 재생한다. 꺼져 있으면 화면을 열지 않고 깨운다. */
    suspend fun resume(): Boolean

    /** 눈에 덜 띄는 방법부터 차례로 깨우며, attempt 가 true 를 돌려주면 멈춘다. canOpen 이면 마지막에 Spotify 화면을 잠깐 연다. */
    suspend fun wakeFor(canOpen: () -> Boolean, attempt: suspend () -> Boolean): Boolean
}

/** 고른 곡을 틀 기기를 정한다. 다른 기기에서 이미 듣는 중일 때만 그 기기에서, 아니면 언제나 이 휴대폰에서 튼다. */
class PhonePlayer(private val api: SpotifyApi, private val spotify: LocalSpotify) {
    /** command 는 기기 id 를 받아 재생한다. null 이면 지금 재생 중인 기기다. 끝내 틀지 못하면 false 다. */
    suspend fun play(canOpen: () -> Boolean, onWaking: () -> Unit, command: suspend (String?) -> Unit): Boolean {
        val isPlayingSomewhere = spotify.isPlaying || isPlaying(api.playback())
        if (isPlayingSomewhere && isAccepted(null, command)) return true
        // 꺼진 뒤에도 목록에 잠깐 남아 있으므로, 꺼진 것을 알면 목록을 믿지 않는다.
        if (spotify.isAwake != false) {
            val phone = findPhone(canGuess = spotify.isAwake == true)
            if (phone != null && isAccepted(phone.id, command) && isPlayingOn(phone)) return true
        }
        onWaking()
        return spotify.wakeFor(canOpen) { tryOnPhone(command) }
    }

    /** 정말 재생 중인지. 휴대폰의 Spotify 가 꺼져도 서버는 한동안 휴대폰에서 재생 중이라고 답한다. */
    fun isPlaying(current: PlaybackResponse?): Boolean {
        if (current?.isPlaying != true) return false
        val isHere = current.device?.name == spotify.deviceName
        return !isHere || spotify.isAwake == null || spotify.isPlaying
    }

    /** 듣던 곡을 잇는다. 다른 기기에서 듣다 멈췄으면 그 기기에서, 아니면 이 휴대폰에서 튼다. current 는 방금 물은 상태다. */
    suspend fun resume(current: PlaybackResponse?, onWaking: () -> Unit): Boolean {
        val device = current?.device
        val isElsewhere = device != null && device.isActive && device.name != spotify.deviceName
        if (isElsewhere && isAccepted(null, api::resume)) return true
        if (spotify.isAwake == false) onWaking()
        return spotify.resume()
    }

    /** Spotify 를 깨워도 기기 목록에는 조금 늦게 나타난다. */
    private suspend fun tryOnPhone(command: suspend (String?) -> Unit): Boolean {
        repeat(TRIES) { count ->
            if (count > 0) delay(RETRY_MS)
            val phone = findPhone(canGuess = spotify.isAwake != false)
            if (phone != null && isAccepted(phone.id, command)) return isPlayingOn(phone)
        }
        return false
    }

    private suspend fun findPhone(canGuess: Boolean): Device? = phoneAmong(api.devices(), spotify.deviceName, canGuess)

    /** 꺼진 기기도 요청은 받아 주므로 정말 재생되는지 본다. */
    private suspend fun isPlayingOn(phone: Device): Boolean {
        spotify.awaitPlaying()?.let { return it }
        repeat(TRIES) {
            delay(RETRY_MS)
            if (api.playback()?.let { it.isPlaying && it.device?.id == phone.id } == true) return true
        }
        return false
    }

    private suspend fun isAccepted(deviceId: String?, command: suspend (String?) -> Unit): Boolean = try {
        command(deviceId)
        true
    } catch (e: SpotifyException) {
        if (e.reason != SpotifyApi.NO_ACTIVE_DEVICE) throw e
        false
    }

    private companion object {
        const val TRIES = 4
        const val RETRY_MS = 1_000L
    }
}

/** 이름이 다르게 등록됐을 수 있어, canGuess 면 목록에 하나뿐인 휴대폰을 이 휴대폰으로 본다. */
fun phoneAmong(devices: List<Device>, name: String?, canGuess: Boolean): Device? {
    val phones = devices.filter { it.id != null && !it.isRestricted && it.type.equals("Smartphone", ignoreCase = true) }
    return phones.firstOrNull { it.name == name } ?: phones.singleOrNull().takeIf { canGuess }
}
