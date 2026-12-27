package app.otolune.playback

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import app.otolune.App
import app.otolune.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** 빠른 설정에서 누르면 재생하거나 멈춘다. 지금 곡도 보여 준다. */
class PlayerTile : TileService() {
    private var watching: Job? = null

    override fun onStartListening() {
        val graph = App.graph(this)
        graph.phoneSession.start()
        graph.playback.refreshInBackground()
        watching?.cancel()
        watching = graph.scope.launch {
            graph.playback.state.map { Triple(it?.title, it?.artist, it?.isPlaying == true) }.distinctUntilChanged()
                .collect { (title, artist, isPlaying) -> show(title, artist, isPlaying) }
        }
    }

    override fun onStopListening() {
        watching?.cancel()
        watching = null
    }

    override fun onClick() {
        val graph = App.graph(this)
        graph.scope.launch {
            // 앱 화면이 없어 안내를 볼 곳이 없으므로 토스트로 보여 준다.
            val notices = launch {
                graph.playback.notices.collect { Toast.makeText(applicationContext, it.message.resolve(applicationContext), Toast.LENGTH_LONG).show() }
            }
            graph.playback.togglePlayAnywhere()
            yield()
            notices.cancel()
        }
    }

    private fun show(title: String?, artist: String?, isPlaying: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (isPlaying) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = title ?: getString(R.string.app_name)
        tile.subtitle = artist ?: getString(R.string.play)
        tile.contentDescription = listOfNotNull(getString(if (isPlaying) R.string.pause else R.string.play), title).joinToString(", ")
        tile.updateTile()
    }
}
