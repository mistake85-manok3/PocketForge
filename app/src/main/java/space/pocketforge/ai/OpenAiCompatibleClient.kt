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

data class ChatTurn(val role: String, val content: String)

class OpenAiCompatibleClient {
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
        history.forEach { turn ->
            messages.put(JSONObject().put("role", turn.role).put("content", turn.content))
        }
        val payload = JSONObject().put("model", model).put("messages", messages).put("stream", true)
        val normalizedBase = baseUrl.trim().trimEnd('/')
        val endpoint = if (normalizedBase.endsWith("/v1")) "$normalizedBase/chat/completions"
            else "$normalizedBase/v1/chat/completions"

        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        http.newCall(request).execute().use { apiResponse ->
            if (!apiResponse.isSuccessful) {
                val errorBody = apiResponse.body?.string().orEmpty().take(1500)
                throw IOException("Ошибка API (${apiResponse.code}): $errorBody")
            }
            val source = apiResponse.body?.source() ?: throw IOException("Пустой ответ сервера.")
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: continue
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                val token = try {
                    JSONObject(data).optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("delta")?.optString("content").orEmpty()
                } catch (_: Exception) { "" }
                if (token.isNotEmpty() && token != "null") withContext(Dispatchers.Main) { onToken(token) }
            }
        }
    }

    suspend fun complete(baseUrl: String, apiKey: String, model: String, history: List<ChatTurn>): String =
        withContext(Dispatchers.IO) {
            require(baseUrl.startsWith("https://")) { "Для API требуется HTTPS." }
            require(apiKey.isNotBlank()) { "Укажи API-ключ." }
            require(model.isNotBlank()) { "Укажи ID модели." }
            val messages = JSONArray()
            history.forEach { turn -> messages.put(JSONObject().put("role", turn.role).put("content", turn.content)) }
            val normalizedBase = baseUrl.trim().trimEnd('/')
            val endpoint = if (normalizedBase.endsWith("/v1")) "$normalizedBase/chat/completions" else "$normalizedBase/v1/chat/completions"
            val payload = JSONObject().put("model", model).put("messages", messages).put("stream", false)
            val request = Request.Builder().url(endpoint).header("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Ошибка API (" + response.code + "): " + response.body?.string().orEmpty().take(1500))
                val body = response.body?.string() ?: throw IOException("Пустой ответ сервера.")
                val result = JSONObject(body).optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content").orEmpty()
                if (result.isBlank() || result == "null") throw IOException("Модель вернула пустой ответ.")
                result
            }
        }

}