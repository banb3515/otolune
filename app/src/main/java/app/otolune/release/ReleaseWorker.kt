package app.otolune.release

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.otolune.App
import app.otolune.MainActivity
import app.otolune.R
import app.otolune.reading.PronunciationStore
import app.otolune.spotify.Album
import app.otolune.spotify.Image
import java.util.concurrent.TimeUnit

const val ACTION_OPEN_ALBUM = "app.otolune.action.OPEN_ALBUM"
private const val EXTRA_ID = "id"
private const val EXTRA_NAME = "name"
private const val EXTRA_COVER = "cover"
private const val EXTRA_DATE = "date"
private const val CHANNEL = "releases"
private const val WORK = "releases"
private val SPOTIFY_ID = Regex("[A-Za-z0-9]+")

/** 하루에 한 번 신곡을 확인해 알린다. */
class ReleaseWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = App.graph(applicationContext)
        // 알릴 수 없을 때 확인하면 본 것으로 적혀 그 신곡을 놓친다.
        if (!graph.auth.isLoggedIn.value || !canNotify(applicationContext)) return Result.success()
        graph.releases.check { notify(applicationContext, it, graph.pronunciation) }
        return Result.success()
    }
}

fun canNotify(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

/** 알림을 켠 가수가 있을 때만 확인한다. */
fun scheduleReleaseCheck(context: Context, isNeeded: Boolean) {
    val work = WorkManager.getInstance(context)
    if (!isNeeded) {
        work.cancelUniqueWork(WORK)
        return
    }
    val request = PeriodicWorkRequestBuilder<ReleaseWorker>(1, TimeUnit.DAYS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
}

// 부르기 전에 canNotify 로 확인한다.
@SuppressLint("MissingPermission")
private suspend fun notify(context: Context, release: NewRelease, pronunciation: PronunciationStore) {
    val manager = NotificationManagerCompat.from(context)
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL, context.getString(R.string.releases_title), NotificationManager.IMPORTANCE_DEFAULT),
    )
    val album = release.album
    val title = pronunciation.reading(album.name)?.let { "${album.name} ($it)" } ?: album.name
    val kind = if (album.type == "single") R.string.release_single else R.string.release_album
    val open = Intent(ACTION_OPEN_ALBUM).setClass(context, MainActivity::class.java)
        .putExtra(EXTRA_ID, album.id).putExtra(EXTRA_NAME, album.name)
        .putExtra(EXTRA_COVER, album.cover).putExtra(EXTRA_DATE, album.releaseDate)
    val code = album.id.hashCode()
    val notification = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(release.artist)
        .setContentText(context.getString(kind, title))
        .setContentIntent(PendingIntent.getActivity(context, code, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .setAutoCancel(true)
        .build()
    manager.notify(CHANNEL, code, notification)
}

/** 알림을 눌러 열 앨범. 다른 앱도 보낼 수 있는 값이라 id 의 모양을 확인한다. */
fun Intent.releasedAlbum(): Album? {
    val id = getStringExtra(EXTRA_ID)?.takeIf(SPOTIFY_ID::matches) ?: return null
    return Album(
        name = getStringExtra(EXTRA_NAME).orEmpty(),
        images = getStringExtra(EXTRA_COVER)?.let { listOf(Image(it)) },
        id = id,
        uri = "spotify:album:$id",
        releaseDate = getStringExtra(EXTRA_DATE),
    )
}
