package app.otolune.spotify

import app.otolune.Message
import app.otolune.R
import app.otolune.Settings
import app.otolune.UserException
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

val SpotifyJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

class NotLoggedInException : UserException(Message(R.string.error_login_required))

private class InvalidGrantException : UserException(Message(R.string.error_login_expired))

/** 로그인 한 번에 쓰는 값. Spotify 앱의 허용 창과 웹 로그인이 함께 쓴다. */
data class LoginRequest(
    val clientId: String,
    val scopes: List<String>,
    val state: String,
    val verifier: String,
    val challenge: String,
    val webUrl: String,
)

/** 비밀키 없이 쓰는 로그인(Authorization Code + PKCE)과 토큰 갱신을 맡는다. */
class SpotifyAuth(
    private val settings: Settings,
    private val http: OkHttpClient,
    private val defaultClientId: String,
    private val accountsUrl: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val refreshLock = Mutex()
    private val _isLoggedIn = MutableStateFlow(settings[REFRESH_TOKEN] != null)
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    /** 앱에 Client ID 가 들어 있으면 사용자가 입력할 것이 없다. */
    val hasBuiltInClientId: Boolean get() = defaultClientId.isNotEmpty()
    val clientId: String get() = defaultClientId.ifEmpty { settings[CLIENT_ID].orEmpty() }

    /** 예전 판에서 로그인했으면 플레이리스트를 고칠 권한이 없어 다시 연결해야 한다. */
    val canEditPlaylists: Boolean get() = settings[GRANTED].orEmpty().split(" ").containsAll(EDIT_SCOPES)

    fun saveClientId(value: String) {
        require(isValidClientId(value)) { "Client ID는 영문과 숫자 32자입니다." }
        settings.put(mapOf(CLIENT_ID to value.trim()))
    }

    /** 로그인을 시작할 값을 만든다. 앱이 도중에 종료돼도 이어지도록 검증값을 저장해 둔다. */
    fun beginLogin(): LoginRequest {
        val verifier = randomToken()
        val state = randomToken()
        settings.put(mapOf(VERIFIER to verifier, STATE to state, STARTED_AT to now().toString()))
        val challenge = challengeOf(verifier)
        val webUrl = "$accountsUrl/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("state", state)
            .addQueryParameter("scope", SCOPES.joinToString(" "))
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", challenge)
            .build().toString()
        return LoginRequest(clientId, SCOPES, state, verifier, challenge, webUrl)
    }

    suspend fun finishLogin(code: String?, state: String?, error: String?) {
        val verifier = settings[VERIFIER]
        val isInTime = now() - (settings[STARTED_AT]?.toLongOrNull() ?: 0) < LOGIN_TIMEOUT_MS
        val isExpected = isInTime && state != null && state == settings[STATE]
        settings.put(listOf(VERIFIER, STATE, STARTED_AT).associateWith { null })
        if (code == null) {
            throw UserException(Message(if (error == null) R.string.error_login_canceled else R.string.error_login_failed))
        }
        if (!isExpected || verifier == null) throw UserException(Message(R.string.error_login_invalid))
        store(
            requestToken(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to REDIRECT_URI,
                "client_id" to clientId,
                "code_verifier" to verifier,
            ),
        )
        _isLoggedIn.value = true
    }

    /** rejected 는 방금 401 을 받은 토큰이다. 그사이 다른 요청이 갱신했으면 새 토큰을 그대로 쓴다. */
    suspend fun accessToken(rejected: String? = null): String = refreshLock.withLock {
        val current = settings[ACCESS_TOKEN]
        val expiresAt = settings[EXPIRES_AT]?.toLongOrNull() ?: 0
        if (current != null && current != rejected && now() < expiresAt - EXPIRY_MARGIN_MS) return current
        val refresh = settings[REFRESH_TOKEN] ?: throw NotLoggedInException()
        val response = try {
            requestToken("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId)
        } catch (e: InvalidGrantException) {
            // refresh token 은 첫 로그인 후 6개월이면 만료된다. 다시 시도해도 소용없어 로그인 화면으로 보낸다.
            logout()
            throw NotLoggedInException()
        }
        // 갱신하는 사이에 로그아웃했으면 토큰을 되살리지 않는다.
        if (settings[REFRESH_TOKEN] != refresh) throw NotLoggedInException()
        store(response)
        response.accessToken
    }

    fun logout() {
        settings.put(listOf(ACCESS_TOKEN, REFRESH_TOKEN, EXPIRES_AT, GRANTED).associateWith { null })
        _isLoggedIn.value = false
    }

    private fun store(response: TokenResponse) = settings.put(
        buildMap {
            put(ACCESS_TOKEN, response.accessToken)
            put(EXPIRES_AT, (now() + response.expiresInSeconds * 1000).toString())
            // 갱신 응답에 새 refresh token 이 없으면 쓰던 것을 계속 쓴다.
            response.refreshToken?.let { put(REFRESH_TOKEN, it) }
            response.scope?.let { put(GRANTED, it) }
        },
    )

    private suspend fun requestToken(vararg fields: Pair<String, String>): TokenResponse =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder().apply { fields.forEach { (key, value) -> add(key, value) } }.build()
            val request = Request.Builder().url("$accountsUrl/api/token").post(form).build()
            http.newCall(request).execute().use { response ->
                val body = response.body.string()
                if ("invalid_grant" in body) throw InvalidGrantException()
                if (!response.isSuccessful) throw UserException(Message(R.string.error_login_server, response.code))
                try {
                    SpotifyJson.decodeFromString<TokenResponse>(body)
                } catch (e: SerializationException) {
                    // 공용 와이파이의 로그인 페이지처럼 엉뚱한 응답이 올 때
                    throw UserException(Message(R.string.error_login_response), e)
                }
            }
        }

    companion object {
        const val REDIRECT_URI = "otolune://callback"
        private const val CLIENT_ID = "client_id"
        private const val ACCESS_TOKEN = "access_token"
        private const val REFRESH_TOKEN = "refresh_token"
        private const val EXPIRES_AT = "expires_at"
        private const val GRANTED = "granted_scopes"
        private const val VERIFIER = "pkce_verifier"
        private const val STATE = "login_state"
        private const val STARTED_AT = "login_started_at"
        private const val LOGIN_TIMEOUT_MS = 10 * 60_000L
        private const val EXPIRY_MARGIN_MS = 60_000L
        private const val TOKEN_BYTES = 48
        private val EDIT_SCOPES = listOf("playlist-modify-public", "playlist-modify-private")
        private val SCOPES = EDIT_SCOPES + listOf(
            "playlist-read-private",
            "playlist-read-collaborative",
            "user-library-read",
            "user-library-modify",
            "user-read-playback-state",
            "user-modify-playback-state",
            "user-read-currently-playing",
            "user-read-recently-played",
            "user-top-read",
        )

        fun isValidClientId(value: String): Boolean = Regex("[0-9a-zA-Z]{32}").matches(value.trim())

        private val encoder = Base64.getUrlEncoder().withoutPadding()

        private fun randomToken(): String =
            encoder.encodeToString(ByteArray(TOKEN_BYTES).also(SecureRandom()::nextBytes))

        fun challengeOf(verifier: String): String =
            encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    }
}
