package app.otolune.ui

import android.annotation.SuppressLint
import android.app.LocaleManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.LocaleList
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.otolune.R
import app.otolune.karaoke.KaraokeBrand
import app.otolune.playback.SPOTIFY_PACKAGE
import app.otolune.playback.SpotifySessionListener
import app.otolune.reading.ReadingBackup
import app.otolune.reading.ReadingScript
import app.otolune.spotify.SpotifyAuth
import app.otolune.widget.PlayerWidgetReceiver
import java.security.MessageDigest
import kotlinx.coroutines.launch

/** Spotify 앱이 재생 알림에 쓰는 채널. */
private const val SPOTIFY_PLAYER_CHANNEL = "playback_channel"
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
            if (!isFirstRun) ActionIcon(R.drawable.ic_back, stringResource(R.string.back), onClick = model::goBack)
            Text(
                if (isFirstRun) stringResource(R.string.welcome) else stringResource(R.string.settings),
                Modifier.padding(start = if (isFirstRun) 20.dp else 4.dp),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        AccountSection(model, onLogin, onOpenWeb)
        LanguageSection()
        ReadingSection(model)
        KaraokeSection(model)
        NotificationSection(model)
        BatterySection()
        SpotifyPlayerSection()
        ReleaseSection(model)
        SessionSection(model)
        WidgetSection()
        VersionSection(model, onOpenWeb)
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
        Section(stringResource(R.string.account), stringResource(R.string.account_connected)) {
            OutlinedButton(onClick = model.auth::logout) { Text(stringResource(R.string.logout)) }
        }
        return
    }
    if (model.auth.hasBuiltInClientId) {
        Section(stringResource(R.string.account), stringResource(R.string.account_description)) {
            Button(onClick = onLogin) { Text(stringResource(R.string.connect)) }
        }
        return
    }
    var clientId by remember { mutableStateOf(model.auth.clientId) }
    val isValid = SpotifyAuth.isValidClientId(clientId)
    Section(
        stringResource(R.string.account),
        stringResource(R.string.client_id_description),
    ) {
        OutlinedButton(onClick = { onOpenWeb(DASHBOARD_URL) }) { Text(stringResource(R.string.open_dashboard)) }
        DashboardValues()
        OutlinedTextField(
            value = clientId,
            onValueChange = { clientId = it.trim() },
            label = { Text("Client ID") },
            supportingText = { Text(stringResource(R.string.client_id_hint)) },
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
        ) { Text(stringResource(R.string.login)) }
    }
}

/** 대시보드에 그대로 옮겨 적을 값. */
@Composable
private fun DashboardValues() {
    val context = LocalContext.current
    val fingerprint = remember { signingFingerprint(context) }
    Column {
        CopyRow("Redirect URI", SpotifyAuth.REDIRECT_URI)
        CopyRow("Android package name", context.packageName)
        if (fingerprint != null) CopyRow("SHA-1 fingerprint", fingerprint)
    }
}

/** 이 앱을 서명한 키의 SHA-1. Spotify 앱이 로그인을 허용할 때 대조한다. */
private fun signingFingerprint(context: Context): String? = context.packageManager
    .getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
    ?.apkContentsSigners?.firstOrNull()
    ?.let { MessageDigest.getInstance("SHA-1").digest(it.toByteArray()) }
    ?.joinToString(":") { "%02X".format(it) }

@Composable
private fun CopyRow(label: String, value: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Column(Modifier.weight(1f)) {
        SecondaryText(label)
        Text(value, color = MaterialTheme.colorScheme.primary)
    }
    TextButton(
        onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, value))) } },
    ) { Text(stringResource(R.string.copy)) }
}

/** 앱 언어를 따로 고르는 기능은 Android 13 부터 있다. 그 아래에서는 휴대폰 언어를 따른다. */
@Composable
private fun LanguageSection() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val manager = LocalContext.current.getSystemService(LocaleManager::class.java)
    val fade = LocalLanguageFade.current
    val scope = rememberCoroutineScope()
    Section(stringResource(R.string.language), stringResource(R.string.language_description)) {
        Choices(
            // 언어 이름은 어느 언어로 보고 있어도 알아볼 수 있게 그 언어로 적는다.
            listOf("" to stringResource(R.string.language_system), "ko" to "한국어", "en" to "English"),
            selected = manager.applicationLocales.takeUnless { it.isEmpty }?.get(0)?.language.orEmpty(),
            onSelect = { scope.launch { fade.change { manager.applicationLocales = LocaleList.forLanguageTags(it) } } },
        )
    }
}

private val CHOICES_SHAPE = RoundedCornerShape(16.dp)
private val CHOICE_SHAPE = RoundedCornerShape(12.dp)

/** 몇 가지 중 하나를 고르는 줄. */
@Composable
private fun <T> Choices(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().frost(CHOICES_SHAPE).padding(4.dp).selectableGroup(),
) {
    options.forEach { (value, label) ->
        val isSelected = value == selected
        val colors = MaterialTheme.colorScheme
        val background by animateColorAsState(if (isSelected) colors.primary else Color.Transparent, label = "choice")
        Text(
            label,
            Modifier.weight(1f).clip(CHOICE_SHAPE).background(background)
                .selectable(isSelected, role = Role.RadioButton) { onSelect(value) }
                .padding(vertical = 12.dp),
            color = if (isSelected) colors.onPrimary else colors.onSurface,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun ReadingSection(model: AppViewModel) {
    val isEnabled by model.pronunciation.isEnabled.collectAsState()
    val script by model.pronunciation.script.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SwitchSection(
            stringResource(R.string.reading_title),
            stringResource(R.string.reading_description),
            isEnabled,
            model.pronunciation::setEnabled,
        )
        AnimatedVisibility(isEnabled) {
            Choices(
                listOf(
                    ReadingScript.ROMAJI to stringResource(R.string.script_romaji),
                    ReadingScript.HANGUL to stringResource(R.string.script_hangul),
                ),
                selected = script,
                onSelect = model.pronunciation::setScript,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        BackupButtons(model)
    }
}

@Composable
private fun KaraokeSection(model: AppViewModel) {
    val brands by model.karaoke.brands.collectAsState()
    val both = KaraokeBrand.entries.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SwitchSection(stringResource(R.string.karaoke_title), stringResource(R.string.karaoke_description), brands.isNotEmpty()) { isEnabled ->
            model.karaoke.setBrands(if (isEnabled) both else emptySet())
        }
        AnimatedVisibility(brands.isNotEmpty()) {
            Choices(
                listOf(both to stringResource(R.string.karaoke_both)) + KaraokeBrand.entries.map { setOf(it) to it.label },
                selected = brands,
                onSelect = model.karaoke::setBrands,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

/** 직접 고친 발음을 파일로 옮긴다. */
@Composable
private fun BackupButtons(model: AppViewModel) {
    val revision by model.pronunciation.revision.collectAsState()
    val count = remember(revision) { model.pronunciation.edits().size }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ReadingBackup.MIME_TYPE)) { file ->
        file?.let(model::exportReadings)
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        file?.let(model::importReadings)
    }
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SecondaryText(stringResource(R.string.backup_description, count), maxLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { export.launch(ReadingBackup.FILE_NAME) }, enabled = count > 0) {
                Text(stringResource(R.string.backup_export))
            }
            // 파일 앱마다 JSON 의 종류를 다르게 알려 주어 모든 파일을 보여 준다.
            OutlinedButton(onClick = { import.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.backup_import)) }
        }
    }
}

@Composable
private fun NotificationSection(model: AppViewModel) {
    val isEnabled by model.notificationPlayer.isEnabled.collectAsState()
    SwitchSection(
        stringResource(R.string.player_channel),
        stringResource(R.string.notification_description),
        isEnabled,
        model.notificationPlayer::setEnabled,
    )
}

/** 갤럭시는 화면에 없는 앱을 몇 초 만에 얼려 플레이어와 위젯이 늦게 바뀐다. */
@Composable
private fun BatterySection() {
    val context = LocalContext.current
    var isExempt by remember { mutableStateOf(isBatteryExempt(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { isExempt = isBatteryExempt(context) }
    Section(
        stringResource(R.string.battery_title),
        stringResource(if (isExempt) R.string.battery_allowed else R.string.battery_description),
    ) {
        if (!isExempt) Button(onClick = { requestBatteryExemption(context) }) { Text(stringResource(R.string.battery_allow)) }
    }
}

private fun isBatteryExempt(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

/** Play 스토어는 이 창을 띄우는 앱을 제한하지만 이 앱은 GitHub 로만 배포한다. */
@SuppressLint("BatteryLife")
private fun requestBatteryExemption(context: Context) = openSettings(
    context,
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri()),
    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
)

/** 다른 앱의 알림은 대신 끌 수 없어, Spotify 의 재생 알림을 끄는 화면을 열어 준다. */
@Composable
private fun SpotifyPlayerSection() {
    val context = LocalContext.current
    Section(stringResource(R.string.spotify_player_title), stringResource(R.string.spotify_player_description)) {
        OutlinedButton(
            onClick = {
                openSettings(
                    context,
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, SPOTIFY_PACKAGE)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, SPOTIFY_PLAYER_CHANNEL),
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, SPOTIFY_PACKAGE),
                )
            },
        ) { Text(stringResource(R.string.spotify_player_open)) }
    }
}

/** 기기에 없는 설정 화면이면 다음 것을 연다. */
private fun openSettings(context: Context, vararg screens: Intent) {
    for (screen in screens) {
        try {
            return context.startActivity(screen)
        } catch (e: ActivityNotFoundException) {
            Log.w("Settings", "설정 화면이 없습니다: ${screen.action}", e)
        }
    }
}

@Composable
private fun ReleaseSection(model: AppViewModel) {
    val artists by model.releases.artists.collectAsState()
    Section(stringResource(R.string.releases_title), stringResource(R.string.releases_description)) {
        artists.forEach { artist ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(titleWithReading(artist.name), Modifier.weight(1f))
                ActionIcon(R.drawable.ic_close, stringResource(R.string.releases_turn_off), iconSize = 20.dp) { model.releases.unwatch(artist.id) }
            }
        }
    }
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
        stringResource(R.string.session_title),
        if (isAllowed) {
            stringResource(R.string.session_allowed)
        } else {
            stringResource(R.string.session_description)
        },
    ) {
        if (!isAllowed) Button(onClick = { openListenerSettings(context) }) { Text(stringResource(R.string.session_allow)) }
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
    Section(stringResource(R.string.widget_title), stringResource(R.string.widget_help)) {
        OutlinedButton(
            onClick = {
                AppWidgetManager.getInstance(context)
                    .requestPinAppWidget(ComponentName(context, PlayerWidgetReceiver::class.java), null, null)
            },
        ) { Text(stringResource(R.string.widget_add)) }
    }
}

@Composable
private fun VersionSection(model: AppViewModel, onOpenWeb: (String) -> Unit) {
    val release by model.updates.available.collectAsState()
    val found = release
    val current = stringResource(R.string.version_current, model.updates.currentVersion)
    val description = if (found == null) current else "$current\n${stringResource(R.string.update_available, found.version)}"
    Section(stringResource(R.string.version_title), description) {
        if (found == null) {
            OutlinedButton(onClick = model::checkForUpdate) { Text(stringResource(R.string.update_check)) }
        } else {
            Button(onClick = { onOpenWeb(found.url) }) { Text(stringResource(R.string.update_open)) }
        }
    }
}
