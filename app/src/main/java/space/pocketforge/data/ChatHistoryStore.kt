package space.pocketforge.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Сообщение чата в локальном хранилище. */
data class StoredMessage(val role: String, val text: String)

/**
 * Постоянная история чата в приватном каталоге приложения.
 *
 * Формат — JSON-массив `{role, text}`. Запись атомарная: сначала временный файл,
 * затем переименование, чтобы обрыв не оставил половину истории.
 */
class ChatHistoryStore(context: Context) {
    private val file = File(context.filesDir, FILE_NAME)

    fun load(): List<StoredMessage> = try {
        if (file.exists()) parse(file.readText(Charsets.UTF_8)) else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    fun save(messages: List<StoredMessage>) {
        val kept = trim(messages)
        val payload = JSONArray()
        kept.forEach { message ->
            payload.put(JSONObject().put("role", message.role).put("text", message.text))
        }
        val temp = File(file.parentFile, "$FILE_NAME.tmp")
        temp.writeText(payload.toString(), Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.delete()
            if (!temp.renameTo(file)) temp.delete()
        }
    }

    fun clear() {
        file.delete()
        File(file.parentFile, "$FILE_NAME.tmp").delete()
    }

    companion object {
        const val FILE_NAME = "chat_history.json"

        /** Сколько последних сообщений храним, чтобы файл не рос бесконечно. */
        const val MAX_MESSAGES = 200

        /** Оставляет последние [max] сообщений, сохраняя порядок. */
        fun trim(messages: List<StoredMessage>, max: Int = MAX_MESSAGES): List<StoredMessage> = when {
            max <= 0 -> emptyList()
            messages.size <= max -> messages
            else -> messages.takeLast(max)
        }

        /** Разбирает сохранённый JSON; повреждённые записи пропускает. */
        fun parse(raw: String): List<StoredMessage> {
            val array = try {
                JSONArray(raw)
            } catch (_: Exception) {
                return emptyList()
            }
            return (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val role = item.optString("role").takeIf { it == "user" || it == "assistant" }
                    ?: return@mapNotNull null
                val text = item.optString("text").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                StoredMessage(role, text)
            }
        }
    }
}
