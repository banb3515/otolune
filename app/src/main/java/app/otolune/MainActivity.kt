package app.otolune

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.otolune.playback.SPOTIFY_PACKAGE
import app.otolune.release.ACTION_OPEN_ALBUM
import app.otolune.release.releasedAlbum
import app.otolune.spotify.SpotifyAuth
import app.otolune.ui.AppShell
import app.otolune.ui.AppViewModel
import app.otolune.ui.LocalPronunciation
import app.otolune.ui.OtoluneTheme
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse
import com.spotify.sdk.android.auth.PKCEInformation

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()
    private val spotifyLogin = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val response = AuthorizationClient.getResponse(result.resultCode, result.data)
        model.finishLogin(response.code, response.state, response.error)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(transparent, transparent)
        // 삼성 제스처 막대 뒤에 반투명 판이 깔리지 않게 한다.
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) handle(intent)
        setContent {
            OtoluneTheme {
                CompositionLocalProvider(LocalPronunciation provides model.pronunciation) { Root() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        // 최근 앱 목록에서 다시 열 때는 바로가기를 누른 것이 아니다.
        val isFromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        when {
            intent.action == ACTION_PLAY_LIKED -> if (!isFromHistory) model.playLiked()
            intent.action == ACTION_OPEN_ALBUM -> if (!isFromHistory) intent.releasedAlbum()?.let(model::openAlbum)
            else -> handleLogin(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        // 설정 화면에서 알림 접근을 막 허용하고 돌아온 경우
        model.phoneSession.start()
    }

    /** 시험판만 돌아온 주소를 직접 받는다. 정식판은 Spotify 라이브러리가 받아 spotifyLogin 으로 넘긴다. */
    private fun handleLogin(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val uri = intent.data ?: return
        val callback = SpotifyAuth.REDIRECT_URI.toUri()
        if (uri.scheme != callback.scheme || uri.host != callback.host) return
        model.finishLogin(uri.getQueryParameter("code"), uri.getQueryParameter("state"), uri.getQueryParameter("error"))
    }

    @Composable
    private fun Root() {
        val snackbar = remember { SnackbarHostState() }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val isLoggedIn by model.auth.isLoggedIn.collectAsState()

        LaunchedEffect(isLoggedIn) {
            if (isLoggedIn) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.playback.pollWhileVisible() }
        }
        LaunchedEffect(Unit) {
            model.playback.notices.collect { notice ->
                val result = snackbar.showSnackbar(
                    notice.message.resolve(this@MainActivity),
                    actionLabel = getString(R.string.open_spotify).takeIf { notice.needsSpotify },
                    duration = if (notice.isBrief) SnackbarDuration.Short else SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) openSpotify(null)
            }
        }
        AppShell(model, snackbar, onLogin = ::login, onOpenWeb = ::openWeb, onOpenSpotify = ::openSpotify)
    }

    /** Spotify 앱이 있으면 그 앱의 허용 창이, 없으면 웹 로그인 창이 뜬다. 시험판은 모의 서버로 간다. */
    private fun login() {
        val login = model.auth.beginLogin()
        if (BuildConfig.DEBUG) return openWeb(login.webUrl)
        val request = AuthorizationRequest
            .Builder(login.clientId, AuthorizationResponse.Type.CODE, SpotifyAuth.REDIRECT_URI)
            .setScopes(login.scopes.toTypedArray())
            .setState(login.state)
            .setPkceInformation(PKCEInformation.sha256(login.verifier, login.challenge))
            .build()
        spotifyLogin.launch(AuthorizationClient.createLoginActivityIntent(this, request))
    }

    private fun openWeb(url: String) {
        try {
            CustomTabsIntent.Builder().build().launchUrl(this, url.toUri())
        } catch (e: ActivityNotFoundException) {
            model.playback.notify(UserException(Message(R.string.error_browser), e))
        }
    }

    private fun openSpotify(uri: String?) {
        val intent = if (uri != null) {
            Intent(Intent.ACTION_VIEW, uri.toUri()).setPackage(SPOTIFY_PACKAGE)
        } else {
            packageManager.getLaunchIntentForPackage(SPOTIFY_PACKAGE)
        }
        try {
            startActivity(intent ?: throw ActivityNotFoundException())
        } catch (e: ActivityNotFoundException) {
            model.playback.notify(UserException(Message(R.string.error_no_spotify), e))
        }
    }
}
