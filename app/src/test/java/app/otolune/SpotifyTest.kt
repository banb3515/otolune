package app.otolune

import app.otolune.playback.NowPlaying
import app.otolune.playback.Source
import app.otolune.spotify.Artist
import app.otolune.spotify.CopyRemover
import app.otolune.spotify.NotLoggedInException
import app.otolune.spotify.PendingRestore
import app.otolune.spotify.PlaylistSnapshot
import app.otolune.spotify.SpotifyApi
import app.otolune.spotify.SpotifyAuth
import app.otolune.spotify.SpotifyException
import app.otolune.spotify.named
import java.io.IOException
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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

class MemorySettings : ListedSettings {
    private val values = mutableMapOf<String, String>()
    override fun get(key: String) = values[key]
    override fun all() = values.toMap()
    override fun put(values: Map<String, String?>) =
        values.forEach { (key, value) -> if (value == null) this.values.remove(key) else this.values[key] = value }
}

class SpotifyTest {
    private val server = MockWebServer()
    private val settings = MemorySettings()
    private var time = 1_000_000L
    private lateinit var auth: SpotifyAuth
    private lateinit var api: SpotifyApi

    @Before
    fun setUp() {
        server.start()
        val base = server.url("/").toString().removeSuffix("/")
        val http = OkHttpClient()
        auth = SpotifyAuth(settings, http, "a".repeat(32), base) { time }
        api = SpotifyApi(auth, http, "$base/v1") { time }
    }

    @After
    fun tearDown() = server.close()

    private fun reply(code: Int, body: String = "", vararg headers: Pair<String, String>) = server.enqueue(
        MockResponse.Builder().code(code).body(body).apply { headers.forEach { (k, v) -> addHeader(k, v) } }.build(),
    )

    private fun token(name: String) = reply(200, """{"access_token":"$name","expires_in":3600,"refresh_token":"r-$name"}""")

    private fun login() = runBlocking {
        token("first")
        val state = auth.beginLogin().webUrl.toHttpUrl().queryParameter("state")
        auth.finishLogin("code", state, null)
        server.takeRequest()
    }

    @Test
    fun `로그인 주소의 확인값은 토큰을 받을 때 보내는 검증값과 짝이 맞는다`() = runBlocking {
        token("first")
        val url = auth.beginLogin().webUrl.toHttpUrl()
        auth.finishLogin("code", url.queryParameter("state"), null)

        val form = server.takeRequest().body!!.utf8()
        val verifier = Regex("code_verifier=([^&]+)").find(form)!!.groupValues[1]
        assertEquals(url.queryParameter("code_challenge"), SpotifyAuth.challengeOf(verifier))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
        assertTrue(auth.isLoggedIn.value)
    }

    @Test
    fun `state 가 다르면 로그인을 거절한다`() {
        auth.beginLogin()
        assertThrows(IOException::class.java) { runBlocking { auth.finishLogin("code", "가짜", null) } }
        assertFalse(auth.isLoggedIn.value)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `토큰이 만료되면 갱신해서 쓴다`() = runBlocking {
        login()
        assertEquals("first", auth.accessToken())
        time += 3_600_000
        token("second")
        assertEquals("second", auth.accessToken())
        assertTrue("refresh_token=r-first" in server.takeRequest().body!!.utf8())
    }

    @Test
    fun `갱신이 거절되면 로그아웃한다`() {
        login()
        time += 3_600_000
        reply(400, """{"error":"invalid_grant"}""")
        assertThrows(NotLoggedInException::class.java) { runBlocking { auth.accessToken() } }
        assertFalse(auth.isLoggedIn.value)
    }

    @Test
    fun `401 을 받으면 토큰을 갱신해 한 번 더 보낸다`() = runBlocking {
        login()
        reply(401)
        token("second")
        reply(200, """{"devices":[{"id":"x","name":"PC","type":"Computer"}]}""")
        assertEquals("PC", api.devices().single().name)
        repeat(2) { server.takeRequest() }
        assertEquals("Bearer second", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `한도에 걸리면 정해진 시간 동안 요청을 보내지 않는다`() = runBlocking {
        login()
        reply(429, "", "Retry-After" to "30")
        assertThrows(SpotifyException::class.java) { runBlocking { api.devices() } }
        val sent = server.requestCount
        assertThrows(SpotifyException::class.java) { runBlocking { api.devices() } }
        assertEquals(sent, server.requestCount)
        time += 31_000
        reply(200, """{"devices":[]}""")
        assertTrue(api.devices().isEmpty())
    }

    @Test
    fun `좋아요 확인은 40곡씩 나눠 보낸다`() = runBlocking {
        login()
        reply(200, List(40) { true }.toString())
        reply(200, List(5) { false }.toString())
        val result = api.areLiked(List(45) { "spotify:track:$it" })
        assertEquals(40, result.count { it.value })
        assertEquals(45, result.size)
    }

    @Test
    fun `재생 중인 기기가 없으면 null 이다`() = runBlocking {
        login()
        reply(204)
        assertNull(api.playback())
    }

    @Test
    fun `플레이리스트의 새 응답과 옛 응답을 모두 읽고 빈 항목은 넘긴다`() = runBlocking {
        login()
        reply(200, """{"items":[{"item":{"uri":"a","name":"새"}},{"track":{"uri":"b","name":"옛"}},{"item":null}],"total":3}""")
        assertEquals(listOf("새", "옛", null), api.playlistTracks("p", 0).items.map { it?.content?.name })
        assertEquals("/v1/playlists/p/items?limit=50&offset=0", server.takeRequest().target)
    }

    @Test
    fun `최근 들은 곡과 자주 듣는 곡을 읽는다`() = runBlocking {
        login()
        reply(200, """{"items":[{"track":{"uri":"a","name":"최근"},"played_at":"x"}],"next":null}""")
        reply(200, """{"items":[{"uri":"b","name":"자주"}],"total":1,"next":null}""")
        assertEquals("최근", api.recentTracks().single().name)
        assertEquals("자주", api.topTracks().single().name)
    }

    @Test
    fun `로그인을 취소하면 요청을 보내지 않고 알린다`() {
        auth.beginLogin()
        val error = assertThrows(UserException::class.java) { runBlocking { auth.finishLogin(null, null, null) } }
        assertEquals(Message(R.string.error_login_canceled), error.userMessage)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `다시 로그인하다 실패해도 쓰던 로그인은 남는다`() {
        login()
        val state = auth.beginLogin().state
        reply(400, """{"error":"invalid_grant"}""")
        assertThrows(IOException::class.java) { runBlocking { auth.finishLogin("code", state, null) } }
        assertTrue(auth.isLoggedIn.value)
        assertEquals("first", runBlocking { auth.accessToken() })
    }

    @Test
    fun `시작한 지 오래된 로그인은 받지 않는다`() {
        val state = auth.beginLogin().state
        time += 11 * 60_000
        assertThrows(IOException::class.java) { runBlocking { auth.finishLogin("code", state, null) } }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `로그인 서버가 엉뚱한 응답을 줘도 IOException 으로 알린다`() {
        val state = auth.beginLogin().state
        reply(200, "<html>와이파이 로그인</html>")
        assertThrows(IOException::class.java) { runBlocking { auth.finishLogin("code", state, null) } }
        assertFalse(auth.isLoggedIn.value)
    }

    @Test
    fun `재생목록에 넣을 곡은 주소로 보낸다`() = runBlocking {
        login()
        reply(204)
        api.addToQueue("spotify:track:a", "pc")
        server.takeRequest().run {
            assertEquals("POST", method)
            assertEquals("/v1/me/player/queue?uri=spotify%3Atrack%3Aa&device_id=pc", target)
        }
    }

    @Test
    fun `플레이리스트에 넣고 빼고 옮긴다`() = runBlocking {
        login()
        repeat(4) { reply(200, """{"snapshot_id":"s"}""") }
        api.addToPlaylist("p", List(150) { "spotify:track:$it" })
        api.removeFromPlaylist("p", listOf("spotify:track:a"))
        api.movePlaylistItem("p", from = 0, to = 2)
        repeat(2) { assertEquals("POST", server.takeRequest().method) }
        server.takeRequest().run {
            assertEquals("DELETE", method)
            assertEquals("/v1/playlists/p/items", target)
            assertEquals("""{"items":[{"uri":"spotify:track:a"}]}""", body!!.utf8())
        }
        // Spotify 는 옮기기 전의 자리를 기준으로 「이 앞에 넣기」를 받는다.
        assertEquals("""{"range_start":0,"insert_before":3}""", server.takeRequest().body!!.utf8())
    }

    private val pending = MemorySettings()
    private val copyRemover by lazy { CopyRemover(api, pending, retryWaitsMs = listOf(0, 0)) }
    private val song = PendingRestore("p", "spotify:track:a", "곡", position = 5)

    private fun page(vararg ids: String) = ids.joinToString(",", """{"items":[""", """],"total":1}""") {
        """{"item":{"uri":"spotify:track:$it","name":"$it"}}"""
    }

    private fun methods(count: Int) = List(count) { server.takeRequest().run { "$method ${body?.utf8()?.substringAfter("position", "").orEmpty()}" } }

    @Test
    fun `여러 번 담긴 곡을 빼고 하나를 제자리에 넣는다`() = runBlocking {
        login()
        repeat(2) { reply(200, """{"snapshot_id":"s$it"}""") }
        assertEquals("s1", copyRemover.keepOne(song).id)
        assertEquals(listOf("DELETE ", "POST \":5}"), methods(2))
        copyRemover.finishPending()
        assertEquals(null, pending["pending"])
    }

    @Test
    fun `다시 넣지 못한 곡은 적어 두었다가 다음에 넣는다`() = runBlocking {
        login()
        reply(200, """{"snapshot_id":"s"}""")
        repeat(3) { reply(500, "{}") }
        assertThrows(java.io.IOException::class.java) { runBlocking { copyRemover.keepOne(song) } }
        methods(4)
        reply(200, page("b", "c"))
        reply(200, """{"snapshot_id":"s"}""")
        CopyRemover(api, pending).finishPending()
        assertEquals(listOf("GET ", "POST \":2}"), methods(2))
        assertEquals(null, pending["pending"])
    }

    @Test
    fun `못 넣은 곡이 남아 있으면 그 곡부터 넣고 정리한다`() = runBlocking {
        login()
        reply(200, """{"snapshot_id":"s"}""")
        repeat(3) { reply(500, "{}") }
        assertThrows(java.io.IOException::class.java) { runBlocking { copyRemover.keepOne(song) } }
        methods(4)
        repeat(3) { reply(500, "{}") }
        var isStarted = false
        assertThrows(java.io.IOException::class.java) { runBlocking { copyRemover.whileCleaning { isStarted = true } } }
        assertEquals(false, isStarted)
        methods(3)
        reply(200, page("b", "c"))
        reply(200, """{"snapshot_id":"s"}""")
        copyRemover.whileCleaning { assertEquals(null, pending["pending"]) }
        assertEquals(listOf("GET ", "POST \":2}"), methods(2))
    }

    @Test
    fun `넣었는데 응답만 놓쳤으면 두 번 넣지 않는다`() = runBlocking {
        login()
        reply(200, """{"snapshot_id":"s"}""")
        reply(502, "{}")
        reply(200, page("b", "a"))
        reply(200, """{"snapshot_id":"now"}""")
        assertEquals("now", copyRemover.keepOne(song).id)
        assertEquals(listOf("DELETE ", "POST \":5}", "GET ", "GET "), methods(4))
    }

    @Test
    fun `Spotify 가 빼기를 거절하면 아무것도 넣지 않는다`() = runBlocking {
        login()
        reply(403, "{}")
        assertThrows(SpotifyException::class.java) { runBlocking { copyRemover.keepOne(song) } }
        assertEquals(null, pending["pending"])
        assertEquals(listOf("DELETE "), methods(1))
    }

    @Test
    fun `앞으로 옮길 때는 목표 자리를 그대로 보낸다`() = runBlocking {
        login()
        reply(200, """{"snapshot_id":"s"}""")
        assertEquals("s", api.movePlaylistItem("p", from = 5, to = 1, PlaylistSnapshot("old")).id)
        assertEquals("""{"range_start":5,"insert_before":1,"snapshot_id":"old"}""", server.takeRequest().body!!.utf8())
    }

    @Test
    fun `새 플레이리스트는 비공개로 만든다`() = runBlocking {
        login()
        reply(201, """{"id":"new","uri":"spotify:playlist:new","name":"밤","owner":{"id":"me"}}""")
        assertEquals("me", api.createPlaylist("밤").owner?.id)
        server.takeRequest().run {
            assertEquals("/v1/me/playlists", target)
            assertEquals("""{"name":"밤","public":false}""", body!!.utf8())
        }
    }

    @Test
    fun `아티스트의 앨범은 한 번에 10장까지 묻는다`() = runBlocking {
        login()
        reply(200, """{"items":[{"id":"x","name":"앨범","release_date":"2024-05-01","album_type":"single"}],"total":1}""")
        val album = api.artistAlbums("a", 0).items.single()!!
        assertEquals("2024", album.year)
        assertEquals("/v1/artists/a/albums?include_groups=album%2Csingle&limit=10&offset=0", server.takeRequest().target)
    }

    @Test
    fun `플레이리스트 편집 권한은 받은 권한을 보고 안다`() = runBlocking {
        login()
        assertFalse(auth.canEditPlaylists)
        reply(200, """{"access_token":"b","expires_in":3600,"refresh_token":"r","scope":"user-top-read playlist-modify-public playlist-modify-private"}""")
        auth.finishLogin("code", auth.beginLogin().state, null)
        assertTrue(auth.canEditPlaylists)
    }

    private fun playing(source: Source, title: String, isPlaying: Boolean, at: Long) =
        NowPlaying(source, title, "가수", isPlaying = isPlaying, measuredAt = at, positionMs = 1000, durationMs = 5000)

    @Test
    fun `휴대폰이 멈춰 있고 다른 기기에서 듣는 중이면 다른 기기의 곡을 고른다`() {
        val phone = playing(Source.PHONE, "A", isPlaying = false, at = 100)
        val web = playing(Source.WEB, "B", isPlaying = true, at = 200)
        assertEquals("B", NowPlaying.choose(phone, web, 300)?.title)
        assertEquals("A", NowPlaying.choose(phone.copy(isPlaying = true), web, 300)?.title)
        assertEquals("A", NowPlaying.choose(phone, web, 200 + NowPlaying.FRESH_MS)?.title)
    }

    @Test
    fun `방금 휴대폰에서 멈췄으면 예전 Web 상태로 되돌아가지 않는다`() {
        val phone = playing(Source.PHONE, "A", isPlaying = false, at = 300)
        val web = playing(Source.WEB, "A", isPlaying = true, at = 200)
        assertEquals(false, NowPlaying.choose(phone, web, 310)?.isPlaying)
    }

    @Test
    fun `휴대폰의 Spotify 가 꺼지면 서버가 재생 중이라고 해도 그 자리에 멈춘다`() {
        val web = playing(Source.WEB, "A", isPlaying = true, at = 200).copy(deviceName = "폰", positionMs = 4_000)
        val last = playing(Source.PHONE, "A", isPlaying = true, at = 0).pausedAt(1_500)

        val real = NowPlaying.withoutGhost(web, phone = null, phoneName = "폰", last = last)
        assertEquals(false, real?.isPlaying)
        assertEquals(last.positionMs, real?.positionAt(60_000))
        assertEquals(4_000L, NowPlaying.withoutGhost(web, null, "폰", last.copy(title = "B"))?.positionAt(60_000))
    }

    @Test
    fun `다른 기기나 휴대폰에서 정말 재생 중이면 서버의 답을 그대로 쓴다`() {
        val web = playing(Source.WEB, "A", isPlaying = true, at = 200).copy(deviceName = "PC")
        val phone = playing(Source.PHONE, "A", isPlaying = true, at = 100)

        assertEquals(web, NowPlaying.withoutGhost(web, phone = null, phoneName = "폰", last = null))
        val here = web.copy(deviceName = "폰")
        assertEquals(here, NowPlaying.withoutGhost(here, phone, "폰", last = null))
        assertEquals(here, NowPlaying.withoutGhost(here, phone = null, phoneName = null, last = null))
    }

    @Test
    fun `재생 위치는 흐른 시간을 더하되 곡 길이를 넘지 않는다`() {
        val track = playing(Source.WEB, "A", isPlaying = true, at = 0)
        assertEquals(3000, track.positionAt(2000))
        assertEquals(5000, track.positionAt(60_000))
        assertEquals(1000, track.copy(isPlaying = false).positionAt(2000))
    }

    @Test
    fun `위젯은 곡이 끝날 때쯤 바로 묻고 재생 중이 아니면 드물게 묻는다`() {
        val playing = NowPlaying(Source.WEB, "곡", "가수", durationMs = 180_000, positionMs = 60_000, measuredAt = 0, isPlaying = true)
        assertEquals(20_000L, NowPlaying.widgetPollDelay(playing, 0))
        assertEquals(11_500L, NowPlaying.widgetPollDelay(playing, 110_000))
        assertEquals(20_000L, NowPlaying.widgetPollDelay(playing, 500_000))
        assertEquals(60_000L, NowPlaying.widgetPollDelay(playing.copy(isPlaying = false), 0))
        assertEquals(60_000L, NowPlaying.widgetPollDelay(null, 0))
    }

    @Test
    fun `화면에 보이는 이름으로 가수를 찾는다`() {
        val artists = listOf(Artist("이름만"), Artist("Mrs. GREEN APPLE", "m"), Artist("Tyler, The Creator", "t"))
        assertEquals("t", artists.named("The Creator")?.id)
        assertEquals("m", artists.named("Mrs. GREEN APPLE")?.id)
        assertEquals("m", artists.named("다른 표기")?.id)
        assertNull(listOf(Artist("이름만")).named("이름만"))
    }
}
