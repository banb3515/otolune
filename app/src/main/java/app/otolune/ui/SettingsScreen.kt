package app.otolune.ui

import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.otolune.R
import app.otolune.playback.SpotifySessionListener
import app.otolune.spotify.SpotifyAuth
import app.otolune.widget.PlayerWidgetReceiver
import kotlinx.coroutines.launch

private const val DASHBOARD_URL = "https://developer.spotify.com/dashboard"

/** isFirstRun 이면 로그인 전 첫 화면이라 뒤로 갈 곳이 없다. */
@Composable
fun SettingsScreen(model: AppViewModel, isFirstRun: Boolean, onLogin: () -> Unit, onOpenWeb: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(top = 12.dp, bottom = LocalBottomInset.current + 24.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!isFirstRun) ActionIcon(R.drawable.ic_back, "뒤로", onClick = model::goBack)
            Text(
                if (isFirstRun) "Otolune 시작하기" else "설정",
                Modifier.padding(start = if (isFirstRun) 20.dp else 4.dp),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        AccountSection(model, onLogin, onOpenWeb)
        ReadingSection(model)
        NotificationSection(model)
        SessionSection(model)
        WidgetSection()
    }
}

@Composable
private fun Section(title: String, description: String, content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().widthIn(max = 640.dp).padding(horizontal = 20.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    Text(title, style = MaterialTheme.typography.titleLarge)
    Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    content()
}

@Composable
private fun AccountSection(model: AppViewModel, onLogin: () -> Unit, onOpenWeb: (String) -> Unit) {
    val isLoggedIn by model.auth.isLoggedIn.collectAsState()
    if (isLoggedIn) {
        Section("Spotify 계정", "연결되었습니다.") {
            OutlinedButton(onClick = model.auth::logout) { Text("로그아웃") }
        }
        return
    }
    if (model.auth.hasBuiltInClientId) {
        Section("Spotify 계정", "Spotify 계정을 연결하면 플레이리스트와 좋아요 표시한 곡을 불러옵니다.") {
            Button(onClick = onLogin) { Text("Spotify 연결하기") }
        }
        return
    }
    var clientId by remember { mutableStateOf(model.auth.clientId) }
    val isValid = SpotifyAuth.isValidClientId(clientId)
    Section(
        "Spotify 계정",
        "플레이리스트와 좋아요 표시한 곡을 불러오려면 Spotify 개발자 앱의 Client ID가 필요합니다. " +
            "대시보드에서 앱을 만들 때 Web API를 선택하고, 아래 Redirect URI를 그대로 입력해 주세요.",
    ) {
        OutlinedButton(onClick = { onOpenWeb(DASHBOARD_URL) }) { Text("Spotify 대시보드 열기") }
        RedirectUriRow()
        OutlinedTextField(
            value = clientId,
            onValueChange = { clientId = it.trim() },
            label = { Text("Client ID") },
            supportingText = { Text("영문과 숫자 32자") },
            isError = clientId.isNotEmpty() && !isValid,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = isValid,
            onClick = {
                model.auth.saveClientId(clientId)
                onLogin()
            },
        ) { Text("Spotify 로그인") }
    }
}

@Composable
private fun RedirectUriRow() = Row(verticalAlignment = Alignment.CenterVertically) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Text(SpotifyAuth.REDIRECT_URI, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
    TextButton(
        onClick = {
            val clip = ClipData.newPlainText("Redirect URI", SpotifyAuth.REDIRECT_URI)
            scope.launch { clipboard.setClipEntry(ClipEntry(clip)) }
        },
    ) { Text("복사") }
}

@Composable
private fun ReadingSection(model: AppViewModel) {
    val isEnabled by model.pronunciation.isEnabled.collectAsState()
    SwitchSection(
        "한글 발음 표시",
        "일본어 제목 옆에 한글 발음을 표시합니다. 위젯과 알림창에도 적용됩니다.",
        isEnabled,
        model.pronunciation::setEnabled,
    )
}

@Composable
private fun NotificationSection(model: AppViewModel) {
    val isEnabled by model.notificationPlayer.isEnabled.collectAsState()
    SwitchSection(
        "알림창 플레이어",
        "한글 발음이 포함된 플레이어를 알림창에 표시합니다. Spotify의 플레이어와는 별도로 표시됩니다.",
        isEnabled,
        model.notificationPlayer::setEnabled,
    )
}

@Composable
private fun SwitchSection(title: String, description: String, isEnabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(isEnabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = isEnabled, onCheckedChange = null)
    }
}

@Composable
private fun SessionSection(model: AppViewModel) {
    val context = LocalContext.current
    var isAllowed by remember { mutableStateOf(model.phoneSession.hasPermission()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { isAllowed = model.phoneSession.hasPermission() }
    Section(
        "재생 정보 연동",
        if (isAllowed) {
            "휴대폰의 Spotify와 연동되어 곡이 바뀌면 앱과 위젯에 바로 반영됩니다."
        } else {
            "알림 접근을 허용하면 곡이 바뀔 때 앱과 위젯에 바로 반영됩니다. Spotify 재생 정보만 사용하며 알림 내용은 읽지 않습니다."
        },
    ) {
        if (!isAllowed) Button(onClick = { openListenerSettings(context) }) { Text("알림 접근 허용하기") }
    }
}

private fun openListenerSettings(context: Context) {
    val component = ComponentName(context, SpotifySessionListener::class.java)
    context.startActivity(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString()),
    )
}

@Composable
private fun WidgetSection() {
    val context = LocalContext.current
    Section("홈 화면 위젯", "위젯을 길게 눌러 크기를 조절하면 레이아웃이 자동으로 바뀝니다.") {
        OutlinedButton(
            onClick = {
                AppWidgetManager.getInstance(context)
                    .requestPinAppWidget(ComponentName(context, PlayerWidgetReceiver::class.java), null, null)
            },
        ) { Text("홈 화면에 추가") }
    }
}
