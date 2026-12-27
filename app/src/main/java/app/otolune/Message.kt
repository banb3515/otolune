package app.otolune

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.io.IOException

/** 화면에 보일 때의 앱 언어로 옮기는 문구. args 에는 다른 Message 를 넣을 수 있다. */
data class Message(@StringRes val id: Int, val args: List<Any>) {
    constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())

    fun resolve(context: Context): String {
        val resolved = args.map { if (it is Message) it.resolve(context) else it }
        return context.getString(id, *resolved.toTypedArray()).trim()
    }
}

@Composable
fun Message.text(): String = resolve(LocalContext.current)

/** 사용자에게 그대로 보여 줄 문구가 있는 오류. */
open class UserException(val userMessage: Message, cause: Throwable? = null) : IOException(userMessage.toString(), cause)

fun IOException.userMessage(): Message = (this as? UserException)?.userMessage ?: Message(R.string.error_network)
