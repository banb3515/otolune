package app.otolune

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

const val ACTION_PLAY_LIKED = "app.otolune.action.PLAY_LIKED"

/** 앱 아이콘을 길게 누르면 뜨는 바로가기. 앱 언어를 따르도록 실행할 때마다 다시 등록한다. */
fun publishShortcuts(context: Context) {
    val label = context.getString(R.string.shortcut_liked)
    val liked = ShortcutInfo.Builder(context, "liked")
        .setShortLabel(label)
        .setLongLabel(label)
        .setIcon(Icon.createWithResource(context, R.drawable.shortcut_liked))
        .setIntent(Intent(ACTION_PLAY_LIKED).setClass(context, MainActivity::class.java))
        .build()
    context.getSystemService(ShortcutManager::class.java).dynamicShortcuts = listOf(liked)
}
