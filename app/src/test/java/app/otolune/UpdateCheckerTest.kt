package app.otolune

import app.otolune.update.UpdateChecker
import app.otolune.update.UpdateChecker.Companion.isNewer
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UpdateCheckerTest {
    private val server = MockWebServer()
    private val settings = MemorySettings()
    private var time = 10_000_000_000L

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun checker() = UpdateChecker(OkHttpClient(), settings, "0.1.0", server.url("/latest").toString()) { time }

    private fun respond(tag: String, url: String = "https://github.com/banb3515/otolune/releases/tag/$tag") =
        server.enqueue(MockResponse(body = """{"tag_name":"$tag","html_url":"$url","name":"x"}"""))

    @Test
    fun `버전은 숫자로 비교한다`() {
        assertTrue(isNewer("0.10.0", "0.9.0"))
        assertTrue(isNewer("1.0", "0.9.9"))
        assertFalse(isNewer("0.1.0", "0.1"))
        assertFalse(isNewer("0.0.9", "0.1.0"))
        assertFalse(isNewer("nightly", "0.1.0"))
    }

    @Test
    fun `새 판이 있으면 하루에 한 번만 묻고 닫으면 다음 판까지 숨긴다`() = runBlocking {
        respond("v0.2.0")
        val checker = checker()
        checker.checkDaily()
        checker.checkDaily()
        assertEquals(1, server.requestCount)
        assertEquals("0.2.0", checker.available.value?.version)
        checker.dismiss()
        assertTrue(checker().isDismissed.value)
        time += 25 * 60 * 60 * 1000L
        respond("v0.3.0")
        checker.checkDaily()
        assertFalse(checker.isDismissed.value)
        assertEquals("0.3.0", checker.available.value?.version)
    }

    @Test
    fun `같은 판이거나 릴리즈가 없거나 주소가 다르면 알리지 않는다`() = runBlocking {
        respond("v0.1.0")
        assertNull(checker().check())
        server.enqueue(MockResponse(code = 404))
        assertNull(checker().check())
        respond("v9.0.0", url = "https://example.com/releases/")
        val checker = checker()
        checker.checkDaily()
        time += 25 * 60 * 60 * 1000L
        checker.checkDaily()
        assertNull(checker.available.value)
    }
}
