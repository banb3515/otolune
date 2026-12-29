package app.otolune.playback

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** 위젯이나 빠른 설정처럼 앱 화면이 없는 곳에서 조작할 때, 안내를 토스트로 보여 준다. */
suspend fun PlaybackRepository.withToasts(context: Context, command: suspend PlaybackRepository.() -> Unit) = coroutineScope {
    val toasts = launch(start = CoroutineStart.UNDISPATCHED) {
        notices.collect { Toast.makeText(context, it.message.resolve(context), Toast.LENGTH_LONG).show() }
    }
    command()
    // 마지막 안내까지 띄운다.
    yield()
    toasts.cancel()
}
