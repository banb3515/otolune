package app.otolune

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.lifecycle.lifecycleScope
import app.otolune.widget.WidgetContent
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 갤럭시 홈 화면에서 실제로 잡히는 크기에 가깝게 다섯 배치를 한 화면에 그린다. */
class WidgetGalleryActivity : ComponentActivity() {
    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, (48 * density).toInt(), 0, 0)
            setBackgroundColor(0xFF5B7A99.toInt())
        }
        setContentView(ScrollView(this).apply { addView(column) })
        val updater = App.graph(this).widgetUpdater
        lifecycleScope.launch {
            connectToMock()
            App.graph(this@WidgetGalleryActivity).playback.refresh()
            updater.reloadQueue()
        }
        lifecycleScope.launch {
            updater.frame.collectLatest { shown ->
                val widgets = SIZES.map { size ->
                    size to GlanceRemoteViews().compose(this@WidgetGalleryActivity, size) {
                        WidgetContent(shown)
                    }.remoteViews
                }
                column.removeAllViews()
                widgets.forEach { (size, views) ->
                    val frame = FrameLayout(this@WidgetGalleryActivity)
                    frame.addView(views.apply(this@WidgetGalleryActivity, frame), LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                    val params = LinearLayout.LayoutParams(
                        (size.width.value * density).toInt(),
                        (size.height.value * density).toInt(),
                    ).apply { bottomMargin = (12 * density).toInt() }
                    column.addView(frame, params)
                }
            }
        }
    }

    /** 브라우저를 거치지 않고 모의 서버에 로그인한다. */
    private suspend fun connectToMock() {
        val auth = App.graph(this).auth
        if (auth.isLoggedIn.value) return
        val login = auth.beginLogin()
        withContext(Dispatchers.IO) {
            val query = "code_challenge=${login.challenge}&state=x&redirect_uri=otolune://callback"
            val connection = URL("${BuildConfig.SPOTIFY_ACCOUNTS_URL}/authorize?$query").openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.responseCode
        }
        auth.finishLogin("mock", login.state, null)
    }

    private companion object {
        val SIZES = listOf(
            DpSize(181.dp, 102.dp), DpSize(396.dp, 102.dp), DpSize(181.dp, 234.dp), DpSize(396.dp, 234.dp), DpSize(396.dp, 366.dp),
        )
    }
}
