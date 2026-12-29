package app.otolune

import app.otolune.playback.LocalSpotify
import app.otolune.playback.PhonePlayer
import app.otolune.playback.phoneAmong
import app.otolune.spotify.Device
import app.otolune.spotify.PlaybackResponse
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.SpotifyAuth
import app.otolune.spotify.SpotifyException
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val PHONE = "마코토의 폰"
private const val PC_JSON = """{"id":"pc","name":"PC","type":"Computer"}"""
private const val PHONE_JSON = """{"id":"phone","name":"$PHONE","type":"Smartphone"}"""

class PhonePlayerTest {
    private val server = MockWebServer()
    private lateinit var api: SpotifyApi
    private var isPlayingOnPc = false
    private var devices = PC_JSON
    private var activeDevice = PC_JSON
    private var playCode = 404
    private var playError = "Resource not found"

    private val played = mutableListOf<String?>()
    private val command: suspend (String?) -> Unit = { played += it }

    private inner class FakeSpotify(override var isAwake: Boolean?, var isPlayable: Boolean = true) : LocalSpotify {
        var wakes = 0
        var resumes = 0
        override val deviceName = PHONE
        override val isPlaying = false
        override suspend fun resume(): Boolean {
            resumes++
            return isPlayable
        }
        override suspend fun awaitPlaying(): Boolean? = isPlayable.takeIf { isAwake != null }
        override suspend fun wakeFor(canOpen: () -> Boolean, attempt: suspend () -> Boolean): Boolean {
            wakes++
            if (isAwake != null) isAwake = true
            isPlayable = true
            devices = "$PC_JSON,$PHONE_JSON"
            return attempt()
        }
    }

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = when (request.url.encodedPath) {
                    "/api/token" -> """{"access_token":"a","expires_in":3600,"refresh_token":"r"}"""
                    "/v1/me/player/devices" -> """{"devices":[$devices]}"""
                    "/v1/me/player" -> """{"is_playing":$isPlayingOnPc,"device":$activeDevice}"""
                    else -> return MockResponse.Builder().code(playCode)
                        .body("""{"error":{"status":404,"message":"$playError"}}""").build()
                }
                return MockResponse.Builder().code(200).body(body).build()
            }
        }
        server.start()
        val base = server.url("/").toString().removeSuffix("/")
        val http = OkHttpClient()
        val auth = SpotifyAuth(MemorySettings(), http, "a".repeat(32), base)
        api = SpotifyApi(auth, http, "$base/v1")
        runBlocking { auth.finishLogin("code", auth.beginLogin().webUrl.toHttpUrl().queryParameter("state"), null) }
    }

    @After
    fun tearDown() = server.close()

    private fun play(spotify: LocalSpotify) = runBlocking { PhonePlayer(api, spotify).play({ false }, {}, command) }

    @Test
    fun `PC 에서 듣는 중이면 그대로 PC 에서 튼다`() {
        isPlayingOnPc = true
        val spotify = FakeSpotify(isAwake = false)

        assertTrue(play(spotify))
        assertEquals(listOf(null), played)
        assertEquals(0, spotify.wakes)
    }

    @Test
    fun `꺼진 휴대폰에서 재생 중이라는 답은 믿지 않고 휴대폰을 깨운다`() {
        isPlayingOnPc = true
        activeDevice = PHONE_JSON
        val spotify = FakeSpotify(isAwake = false)

        assertTrue(play(spotify))
        assertEquals(listOf("phone"), played)
        assertEquals(1, spotify.wakes)
    }

    @Test
    fun `PC 가 켜져만 있으면 휴대폰을 깨워 휴대폰에서 튼다`() {
        val spotify = FakeSpotify(isAwake = false)

        assertTrue(play(spotify))
        assertEquals(listOf("phone"), played)
        assertEquals(1, spotify.wakes)
    }

    @Test
    fun `휴대폰의 Spotify 가 켜져 있으면 깨우지 않고 바로 튼다`() {
        devices = "$PC_JSON,$PHONE_JSON"
        val spotify = FakeSpotify(isAwake = true)

        assertTrue(play(spotify))
        assertEquals(listOf("phone"), played)
        assertEquals(0, spotify.wakes)
    }

    @Test
    fun `요청은 받았는데 휴대폰에서 소리가 나지 않으면 깨워서 다시 튼다`() {
        devices = "$PC_JSON,$PHONE_JSON"
        val spotify = FakeSpotify(isAwake = true, isPlayable = false)

        assertTrue(play(spotify))
        assertEquals(listOf("phone", "phone"), played)
        assertEquals(1, spotify.wakes)
    }

    @Test
    fun `꺼진 휴대폰이 목록에 남아 있어도 먼저 깨운다`() {
        devices = "$PC_JSON,$PHONE_JSON"
        val spotify = FakeSpotify(isAwake = false)

        assertTrue(play(spotify))
        assertEquals(listOf("phone"), played)
        assertEquals(1, spotify.wakes)
    }

    @Test
    fun `깨우지 못하면 PC 에서 틀지 않고 알린다`() {
        val spotify = object : LocalSpotify by FakeSpotify(isAwake = false) {
            override suspend fun wakeFor(canOpen: () -> Boolean, attempt: suspend () -> Boolean) = false
        }

        assertFalse(play(spotify))
        assertTrue(played.isEmpty())
    }

    @Test
    fun `목록이 없어져 거절되면 깨우지 않고 그대로 알린다`() {
        devices = "$PC_JSON,$PHONE_JSON"
        val spotify = FakeSpotify(isAwake = true)

        val error = assertThrows(SpotifyException::class.java) {
            runBlocking { PhonePlayer(api, spotify).play({ false }, {}) { api.playTracks(listOf("gone"), it) } }
        }
        assertNull(error.reason)
        assertEquals(0, spotify.wakes)
    }

    @Test
    fun `고른 기기가 사라졌으면 깨워서 다시 튼다`() {
        devices = "$PC_JSON,$PHONE_JSON"
        playError = "Device not found"
        val spotify = FakeSpotify(isAwake = true)

        assertFalse(runBlocking { PhonePlayer(api, spotify).play({ false }, {}) { api.playTracks(listOf("a"), it) } })
        assertEquals(1, spotify.wakes)
    }

    @Test
    fun `알림 권한이 없으면 휴대폰에서 정말 나오는지 Spotify 에 묻는다`() {
        devices = "$PC_JSON,$PHONE_JSON"
        val spotify = FakeSpotify(isAwake = null)
        val isPlayed = runBlocking {
            PhonePlayer(api, spotify).play({ false }, {}) {
                played += it
                isPlayingOnPc = true
                activeDevice = PHONE_JSON
            }
        }

        assertTrue(isPlayed)
        assertEquals(listOf("phone"), played)
        assertEquals(0, spotify.wakes)
    }

    private fun resume(spotify: LocalSpotify, device: Device?) = runBlocking {
        PhonePlayer(api, spotify).resume(device?.let { PlaybackResponse(device = it) }, {})
    }

    @Test
    fun `재생 중인 기기가 없으면 재생 단추가 휴대폰을 깨운다`() {
        val spotify = FakeSpotify(isAwake = false)

        assertTrue(resume(spotify, device = null))
        assertEquals(1, spotify.resumes)
    }

    @Test
    fun `꺼진 휴대폰이 마지막 기기로 남아 있어도 깨운다`() {
        val spotify = FakeSpotify(isAwake = false)

        assertTrue(resume(spotify, Device("phone", PHONE, "Smartphone", isActive = true)))
        assertEquals(1, spotify.resumes)
    }

    @Test
    fun `PC 에서 멈춘 곡은 PC 에서 잇는다`() {
        playCode = 200
        val spotify = FakeSpotify(isAwake = false)

        assertTrue(resume(spotify, Device("pc", "PC", "Computer", isActive = true)))
        assertEquals(0, spotify.resumes)
    }

    @Test
    fun `PC 가 그사이 꺼졌으면 휴대폰에서 잇는다`() {
        playError = "Device not found"
        val spotify = FakeSpotify(isAwake = false)

        assertTrue(resume(spotify, Device("pc", "PC", "Computer", isActive = true)))
        assertEquals(1, spotify.resumes)
    }

    @Test
    fun `이름이 다른 휴대폰은 하나뿐이고 켜진 것을 알 때만 고른다`() {
        val other = Device("other", "iPhone", "Smartphone")
        val mine = Device("mine", PHONE, "Smartphone")

        assertEquals(mine, phoneAmong(listOf(other, mine), PHONE, canGuess = false))
        assertEquals(other, phoneAmong(listOf(other), PHONE, canGuess = true))
        assertNull(phoneAmong(listOf(other), PHONE, canGuess = false))
        assertNull(phoneAmong(listOf(other, other.copy(id = "third")), PHONE, canGuess = true))
        assertNull(phoneAmong(listOf(mine.copy(isRestricted = true)), PHONE, canGuess = true))
    }
}
