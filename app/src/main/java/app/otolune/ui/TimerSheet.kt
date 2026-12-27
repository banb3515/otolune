package app.otolune.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.otolune.Message
import app.otolune.R
import app.otolune.playback.SleepTimer
import app.otolune.text
import java.util.Date
import kotlinx.coroutines.delay

private val PRESETS = listOf(5, 10, 30, 60, 120)
private const val DEFAULT_MINUTES = 45
private val CHIP = RoundedCornerShape(16.dp)

/** 남은 시간(ms). 타이머가 꺼져 있으면 null 이다. */
@Composable
fun rememberTimerLeft(timer: SleepTimer): Long? {
    val endsAt by timer.endsAt.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endsAt) {
        while (endsAt != null) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    return endsAt?.let { (it - now).coerceAtLeast(0) }
}

/** 단추에 넣는 짧은 표시. 1분 아래로는 초를 보여 준다. */
fun shortDuration(ms: Long): Message {
    val seconds = (ms + 999) / 1000
    if (seconds < 60) return Message(R.string.duration_seconds, seconds)
    return minutesText(((seconds + 59) / 60).toInt())
}

fun minutesText(minutes: Int): Message = when {
    minutes < 60 -> Message(R.string.duration_minutes, minutes)
    minutes % 60 == 0 -> Message(R.string.duration_hours, minutes / 60)
    else -> Message(R.string.duration_hours_minutes, minutes / 60, minutes % 60)
}

@Composable
fun TimerSheet(timer: SleepTimer, onDone: () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    val endsAt by timer.endsAt.collectAsState()
    val left = rememberTimerLeft(timer)
    var isCustom by remember { mutableStateOf(false) }
    fun start(minutes: Int) {
        timer.set(minutes)
        onDone()
    }
    Text(stringResource(R.string.timer_title), style = MaterialTheme.typography.titleLarge)
    val end = endsAt
    if (end != null && left != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.timer_left, shortDuration(left).text()), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                SecondaryText(stringResource(R.string.timer_ends, DateFormat.getTimeFormat(LocalContext.current).format(Date(end))))
            }
            TextButton(onClick = { timer.cancel(); onDone() }) { Text(stringResource(R.string.timer_cancel)) }
        }
    } else {
        SecondaryText(stringResource(R.string.timer_description), maxLines = 2)
    }
    AnimatedContent(isCustom, label = "timer") { isEditing ->
        if (isEditing) CustomTime(::start) else Presets(::start) { isCustom = true }
    }
}

@Composable
private fun Presets(onStart: (Int) -> Unit, onCustom: () -> Unit) =
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val chips = PRESETS.map { minutesText(it).text() to { onStart(it) } } + (stringResource(R.string.timer_custom) to onCustom)
        chips.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, onClick) ->
                    Text(
                        label,
                        Modifier.weight(1f).pressable(CHIP, onClick = onClick).frost(CHIP).padding(vertical = 18.dp),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

@Composable
private fun CustomTime(onStart: (Int) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    var hours by remember { mutableIntStateOf(0) }
    var minutes by remember { mutableIntStateOf(DEFAULT_MINUTES) }
    val total = hours * 60 + minutes
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TimeWheel(24, hours, stringResource(R.string.timer_hours), Modifier.weight(1f)) { hours = it }
        TimeWheel(60, minutes, stringResource(R.string.timer_minutes), Modifier.weight(1f)) { minutes = it }
    }
    Button(onClick = { onStart(total) }, enabled = total > 0, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text(if (total == 0) stringResource(R.string.timer_choose) else stringResource(R.string.timer_start, minutesText(total).text()))
    }
}
