package app.otolune.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 아래에서 올라오는 재생 화면의 위치. 여닫기와 끌기가 이 값 하나만 바꾼다.
 * 손을 떼면 어디에 있든 끝까지 열리거나 닫힌다.
 */
class PlayerSheet(private val scope: CoroutineScope, isOpen: Boolean) {
    /** 0 이면 다 열렸고 1 이면 다 내려갔다. */
    var hidden by mutableFloatStateOf(if (isOpen) 0f else 1f)
        private set
    var height by mutableIntStateOf(0)
    private var moving: Job? = null

    fun drag(delta: Float) {
        moving?.cancel()
        if (height > 0) hidden = (hidden + delta / height).coerceIn(0f, 1f)
    }

    /** 끌다가 손을 뗀 자리와 빠르기(px/초)로 열어 둘지 정한다. */
    fun staysOpen(velocity: Float): Boolean {
        val speed = if (height > 0) velocity / height else 0f
        return if (speed > FLING || speed < -FLING) speed < 0 else hidden < CLOSE_AT
    }

    fun settle(isOpen: Boolean) {
        moving?.cancel()
        moving = scope.launch {
            animate(hidden, if (isOpen) 0f else 1f, animationSpec = tween(if (isOpen) OPEN_MS else CLOSE_MS)) { value, _ -> hidden = value }
        }
    }

    private companion object {
        /** 이만큼 내려오면 닫는다. */
        const val CLOSE_AT = 0.18f

        /** 1초에 화면의 이 비율보다 빠르게 튕기면 거리와 상관없이 그쪽으로 간다. */
        const val FLING = 1f
        const val OPEN_MS = 280
        const val CLOSE_MS = 220
    }
}
