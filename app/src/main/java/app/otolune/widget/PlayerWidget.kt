package app.otolune.widget

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.provideContent
import app.otolune.App
import app.otolune.playback.PlaybackRepository
import app.otolune.playback.withToasts
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 위젯 하나가 놓인 크기에 맞춰 배치와 표지·버튼 크기가 저절로 바뀐다. */
class PlayerWidget : GlanceAppWidget() {
    // 정해 둔 크기 몇 개로는 남는 공간이 생겨서, 놓인 크기 그대로 그린다.
    override val sizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(setOf(DpSize(380.dp, 220.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val updater = App.graph(context).widgetUpdater
        provideContent {
            val frame by updater.frame.collectAsState()
            // 언어가 바뀌면 내용이 같아도 문구를 다시 읽는다.
            key(frame.language) { WidgetContent(frame) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val store = App.graph(context).pronunciation
        val sample = SAMPLE.copy(
            reading = store.reading(SAMPLE.title),
            upNext = SAMPLE.upNext.map { it.copy(reading = store.reading(it.title)) },
        )
        provideContent { WidgetContent(WidgetFrame(sample)) }
    }

    private companion object {
        val SAMPLE = WidgetState(
            title = "夜に駆ける",
            artist = "YOASOBI",
            durationMs = 258_000,
            positionMs = 97_000,
            isLiked = true,
            shuffle = true,
            repeat = "off",
            tint = 0xFF3A2A4A.toInt(),
            upNext = listOf(
                UpNext("怪獣の花唄", null, "Vaundy"),
                UpNext("ケセラセラ", null, "Mrs. GREEN APPLE"),
                UpNext("春泥棒", null, "ヨルシカ"),
            ),
        )
    }
}

class PlayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlayerWidget()

    /** 시스템이 30분마다 부른다. 휴대폰 세션이 알려 주지 못하는 다른 기기의 재생 상태를 이때 맞춘다. */
    @SuppressLint("MissingSuperCall")
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        redraw(context)
        App.graph(context).playback.refreshInBackground()
    }

    @SuppressLint("MissingSuperCall")
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        redraw(context)

    /** 상위 클래스는 WorkManager 로 그리므로 부르지 않는다. 이유는 WidgetUpdater.render 에 있다. */
    private fun redraw(context: Context) {
        val graph = App.graph(context)
        val pending = goAsync()
        graph.scope.launch {
            graph.widgetUpdater.redraw()
            pending?.finish()
        }
    }
}

/** 시스템이 위젯 단추에 주는 시간은 10초쯤이라, 더 걸리는 일은 앱에서 이어 간다. */
private const val ACTION_MS = 8_000L

private suspend fun control(context: Context, command: suspend PlaybackRepository.() -> Unit) {
    val graph = App.graph(context)
    val job = graph.scope.launch {
        graph.phoneSession.start()
        graph.playback.withToasts(context.applicationContext, command)
    }
    withTimeoutOrNull(ACTION_MS) { job.join() }
}

abstract class PlaybackAction(private val command: suspend PlaybackRepository.() -> Unit) : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = control(context, command)
}

class TogglePlayAction : PlaybackAction({ togglePlay() })
class NextAction : PlaybackAction({ next() })

class PreviousAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        control(context) {
            App.graph(context).widgetUpdater.markGoingBack()
            previous()
        }
    }
}

class LikeAction : PlaybackAction({ state.value?.uri?.let { toggleLike(it) } })
class ShuffleAction : PlaybackAction({ toggleShuffle() })
class RepeatAction : PlaybackAction({ cycleRepeat() })

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val graph = App.graph(context)
        withContext(Dispatchers.Main) {
            try {
                graph.playback.refresh()
            } catch (e: IOException) {
                graph.playback.notify(e)
            }
            graph.widgetUpdater.reloadQueue()
        }
    }
}

/** 다음 곡 목록에서 누른 곡을 앱을 열지 않고 바로 재생한다. */
class PlayUpNextAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val uri = parameters[URI] ?: return
        control(context) { playUpNext(uri) }
    }

    companion object {
        val URI = ActionParameters.Key<String>("uri")
    }
}
