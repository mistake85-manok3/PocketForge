package space.pocketforge.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Сообщение чата с меткой времени. */
data class StoredMessage(
    val role: String,
    val text: String,
    val timestamp: Long = 0L
)

/** Отдельный чат: своя история, своя папка проекта, модель и права агента. */
data class ChatSession(
    val id: String,
    val title: String,
    val projectRootUri: String?,
    val modelId: String,
    val baseUrl: String,
    val protocol: String,
    val createdAt: Long,
    val updatedAt: Long,
    val messages: List<StoredMessage>,
    val agentMode: Boolean = false,
    val fullAccess: Boolean = false,
    val enabledSkillIds: Set<String> = emptySet()
) {
    val lastActivity: Long get() = messages.lastOrNull()?.timestamp?.takeIf { it > 0 } ?: updatedAt
}

/**
 * Хранилище чатов в приватном каталоге приложения.
 *
 * Формат — JSON-объект `{version, sessions[]}`. Запись атомарная: временный файл,
 * затем переименование. Старый одиночный `chat_history.json` переносится в первый чат.
 */
class ChatStore(context: Context) {
    private val context = context
    private val file = File(context.filesDir, FILE_NAME)

    fun load(): List<ChatSession> {
        val stored = try {
            if (file.exists()) parse(file.readText(Charsets.UTF_8)) else emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        if (stored.isNotEmpty()) return stored
        return legacySession()?.let { listOf(it) } ?: emptyList()
    }

    fun save(sessions: List<ChatSession>) {
        val payload = JSONObject().put("version", VERSION)
        val array = JSONArray()
        sessions.forEach { session ->
            val messages = JSONArray()
            trim(session.messages).forEach { message ->
                messages.put(
                    JSONObject()
                        .put("role", message.role)
                        .put("text", message.text)
                        .put("ts", message.timestamp)
                )
            }
            array.put(
                JSONObject()
                    .put("id", session.id)
                    .put("title", session.title)
                    .put("projectRootUri", session.projectRootUri ?: JSONObject.NULL)
                    .put("modelId", session.modelId)
                    .put("baseUrl", session.baseUrl)
                    .put("protocol", session.protocol)
                    .put("createdAt", session.createdAt)
                    .put("updatedAt", session.updatedAt)
                    .put("agentMode", session.agentMode)
                    .put("fullAccess", session.fullAccess)
                    .put("enabledSkillIds", JSONArray(session.enabledSkillIds.sorted()))
                    .put("messages", messages)
            )
        }
        payload.put("sessions", array)
        val temp = File(context.filesDir, "$FILE_NAME.tmp")
        temp.writeText(payload.toString(), Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.delete()
            if (!temp.renameTo(file)) temp.delete()
        }
    }

    private fun parse(raw: String): List<ChatSession> {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return emptyList()
        }
        val array = root.optJSONArray("sessions") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val messages = mutableListOf<StoredMessage>()
            val list = item.optJSONArray("messages")
            if (list != null) {
                for (messageIndex in 0 until list.length()) {
                    val message = list.optJSONObject(messageIndex) ?: continue
                    val role = message.optString("role").takeIf { it == "user" || it == "assistant" }
                        ?: continue
                    val text = message.optString("text").takeIf { it.isNotBlank() } ?: continue
                    messages += StoredMessage(role, text, message.optLong("ts", 0L))
                }
            }
            ChatSession(
                id = id,
                title = item.optString("title").ifBlank { DEFAULT_TITLE },
                projectRootUri = item.optString("projectRootUri").takeIf { it.isNotBlank() },
                modelId = item.optString("modelId"),
                baseUrl = item.optString("baseUrl"),
                protocol = item.optString("protocol").ifBlank { "openai" },
                createdAt = item.optLong("createdAt", 0L),
                updatedAt = item.optLong("updatedAt", 0L),
                messages = messages.toList(),
                agentMode = item.optBoolean("agentMode", false),
                fullAccess = item.optBoolean("fullAccess", false),
                enabledSkillIds = item.optJSONArray("enabledSkillIds")?.let { skills ->
                    (0 until skills.length()).mapNotNull { skillIndex ->
                        skills.optString(skillIndex).takeIf { it.isNotBlank() && it.length <= 120 }
                    }.toSet()
                } ?: emptySet()
            )
        }
    }

    /** Переносит историю из версии до появления нескольких чатов. */
    private fun legacySession(): ChatSession? {
        val legacy = File(context.filesDir, LEGACY_FILE_NAME)
        if (!legacy.exists()) return null
        val messages = try {
            val array = JSONArray(legacy.readText(Charsets.UTF_8))
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val role = item.optString("role").takeIf { it == "user" || it == "assistant" }
                    ?: return@mapNotNull null
                val text = item.optString("text").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                StoredMessage(role, text)
            }
        } catch (_: Exception) {
            return null
        }
        if (messages.isEmpty()) return null
        val prefs = context.getSharedPreferences("app_preferences", Context.MODE_PRIVATE)
        val workspace = context.getSharedPreferences("workspace_preferences", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        return ChatSession(
            id = newId(),
            title = titleFrom(messages.firstOrNull { it.role == "user" }?.text.orEmpty()),
            projectRootUri = workspace.getString("root_uri", null),
            modelId = prefs.getString("model_id", "").orEmpty(),
            baseUrl = prefs.getString("base_url", "").orEmpty(),
            protocol = prefs.getString("protocol", "openai").orEmpty().ifBlank { "openai" },
            createdAt = now,
            updatedAt = now,
            messages = messages,
            agentMode = prefs.getBoolean("agent_mode", false),
            fullAccess = prefs.getBoolean("agent_auto_apply", false)
        )
    }

    companion object {
        const val FILE_NAME = "chats.json"
        const val LEGACY_FILE_NAME = "chat_history.json"
        const val VERSION = 2
        const val MAX_MESSAGES = 200
        const val DEFAULT_TITLE = "Новый чат"

        fun newId(): String = UUID.randomUUID().toString()

        /** Оставляет последние [max] сообщений, сохраняя порядок. */
        fun trim(messages: List<StoredMessage>, max: Int = MAX_MESSAGES): List<StoredMessage> = when {
            max <= 0 -> emptyList()
            messages.size <= max -> messages
            else -> messages.takeLast(max)
        }

        /** Заголовок чата по первому сообщению пользователя. */
        fun titleFrom(text: String): String {
            val single = text.replace(Regex("\\s+"), " ").trim()
            if (single.isBlank()) return DEFAULT_TITLE
            return if (single.length <= MAX_TITLE_LENGTH) single
            else single.take(MAX_TITLE_LENGTH).trimEnd() + "…"
        }

        /** Время сообщения в понятном модели виде: дата и время до секунд (UTC). */
        fun formatTimestamp(timestamp: Long): String {
            val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            format.timeZone = TimeZone.getTimeZone("UTC")
            return format.format(Date(timestamp))
        }

        /** Текст сообщения для модели: с меткой времени, если она известна. */
        fun forModel(message: StoredMessage): String =
            if (message.timestamp > 0) "[${formatTimestamp(message.timestamp)} UTC] ${message.text}"
            else message.text

        /** Текст сообщения для интерфейса: часы и секунды. */
        fun formatClock(timestamp: Long): String {
            val format = SimpleDateFormat("HH:mm:ss", Locale.US)
            return format.format(Date(timestamp))
        }

        const val MAX_TITLE_LENGTH = 48
    }
}
