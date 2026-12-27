package app.otolune

import android.content.SharedPreferences
import androidx.core.content.edit

/** 문자열 저장소. 테스트에서는 메모리 구현으로 바꿔 끼운다. */
interface Settings {
    operator fun get(key: String): String?

    /** 값이 null 이면 지운다. */
    fun put(values: Map<String, String?>)
}

class PreferenceSettings(private val preferences: SharedPreferences) : Settings {
    override fun get(key: String): String? = preferences.getString(key, null)

    override fun put(values: Map<String, String?>) = preferences.edit {
        values.forEach { (key, value) -> if (value == null) remove(key) else putString(key, value) }
    }
}
