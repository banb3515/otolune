package app.otolune

import android.content.SharedPreferences
import androidx.core.content.edit

/** 문자열 저장소. 테스트에서는 메모리 구현으로 바꿔 끼운다. */
interface Settings {
    operator fun get(key: String): String?

    /** 값이 null 이면 지운다. */
    fun put(values: Map<String, String?>)
}

/** 무엇이 들어 있는지도 볼 수 있는 저장소. */
interface ListedSettings : Settings {
    fun all(): Map<String, String>
}

class PreferenceSettings(private val preferences: SharedPreferences) : ListedSettings {
    override fun all(): Map<String, String> =
        preferences.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()

    override fun get(key: String): String? = preferences.getString(key, null)

    override fun put(values: Map<String, String?>) = preferences.edit {
        values.forEach { (key, value) -> if (value == null) remove(key) else putString(key, value) }
    }
}
