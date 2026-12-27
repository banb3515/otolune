package app.otolune.reading

import app.otolune.Message
import app.otolune.R
import app.otolune.UserException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 직접 고친 발음을 옮기는 파일. */
object ReadingBackup {
    const val FILE_NAME = "otolune-readings.json"
    const val MIME_TYPE = "application/json"

    /** 발음 수만 개도 이보다 작다. 엉뚱한 큰 파일을 골랐을 때 메모리를 다 쓰지 않게 한다. */
    const val MAX_BYTES = 4 * 1024 * 1024

    private const val APP = "otolune"
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class Content(val app: String? = null, val version: Int = 1, val readings: Map<String, String>)

    fun encode(readings: Map<String, String>): String =
        json.encodeToString(Content(APP, readings = readings.toSortedMap()))

    fun decode(text: String): Map<String, String> {
        val content = try {
            json.decodeFromString<Content>(text)
        } catch (e: SerializationException) {
            throw UserException(Message(R.string.backup_invalid), e)
        }
        if (content.app != APP) throw UserException(Message(R.string.backup_invalid))
        return content.readings.filter { (title, reading) -> title.isNotBlank() && reading.isNotBlank() }
    }
}
