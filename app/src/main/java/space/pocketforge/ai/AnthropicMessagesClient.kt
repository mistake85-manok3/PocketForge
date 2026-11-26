package space.pocketforge.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class AnthropicMessagesClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(150, TimeUnit.SECONDS)
        .build()

    suspend fun send(
        baseUrl: String,
        apiKey: String,
        model: String,
        history: List<ChatTurn>,
        onToken: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        require(baseUrl.startsWith("https://")) { "Для API требуется HTTPS." }
        require(apiKey.isNotBlank()) { "Укажи API-ключ." }
        require(model.isNotBlank()) { "Укажи ID модели." }

        val messages = JSONArray()
        history.filter { it.role == "user" || it.role == "assistant" }.forEach { turn ->
            messages.put(JSONObject().put("role", turn.role).put("content", turn.content))
        }
        val payload = JSONObject()
            .put("model", model)
            .put("max_tokens", 4096)
            .put("messages", messages)
            .put("stream", true)

        val normalizedBase = baseUrl.trim().trimEnd('/').removeSuffix("/v1")
        val endpoint = "$normalizedBase/v1/messages"
        val request = Request.Builder()
            .url(endpoint)
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        http.newCall(request).execute().use { apiResponse ->
            if (!apiResponse.isSuccessful) {
                val errorBody = apiResponse.body?.string().orEmpty().take(1500)
                throw IOException("Ошибка Anthropic API (${apiResponse.code}): $errorBody")
            }
            val source = apiResponse.body?.source() ?: throw IOException("Пустой ответ сервера.")
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: continue
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty()) continue
                val token = try {
                    val event = JSONObject(data)
                    if (event.optString("type") == "error") {
                        throw IOException(event.optJSONObject("error")?.optString("message") ?: "Ошибка API.")
                    }
                    event.optJSONObject("delta")?.optString("text").orEmpty()
                } catch (error: IOException) {
                    throw error
                } catch (_: Exception) {
                    ""
                }
                if (token.isNotEmpty() && token != "null") withContext(Dispatchers.Main) { onToken(token) }
            }
        }
    }
}
