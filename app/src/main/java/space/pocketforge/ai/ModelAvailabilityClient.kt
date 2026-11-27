package space.pocketforge.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class AvailabilityState { AVAILABLE, UNAVAILABLE, UNKNOWN }

data class ModelAvailability(val state: AvailabilityState, val message: String)

/** Checks the provider's OpenAI-compatible model catalogue. */
class ModelAvailabilityClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun check(baseUrl: String, apiKey: String, modelId: String): ModelAvailability =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank() || modelId.isBlank()) {
                return@withContext ModelAvailability(AvailabilityState.UNKNOWN, "Укажи API-ключ и ID модели.")
            }
            val normalizedBase = baseUrl.trim().trimEnd('/').removeSuffix("/v1")
            if (!normalizedBase.startsWith("https://")) {
                return@withContext ModelAvailability(AvailabilityState.UNKNOWN, "Для проверки требуется HTTPS.")
            }

            val request = Request.Builder()
                .url("$normalizedBase/v1/models")
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()

            try {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val message = when (response.code) {
                            401, 403 -> "Не удалось проверить: проверь API-ключ или права доступа."
                            404 -> "Провайдер не предоставляет каталог моделей."
                            else -> "Сервер временно не ответил (${response.code})."
                        }
                        return@withContext ModelAvailability(AvailabilityState.UNKNOWN, message)
                    }
                    val body = response.body?.string()
                        ?: return@withContext ModelAvailability(AvailabilityState.UNKNOWN, "Сервер вернул пустой список моделей.")
                    val data = JSONObject(body).optJSONArray("data")
                        ?: return@withContext ModelAvailability(AvailabilityState.UNKNOWN, "Ответ сервера не содержит каталог моделей.")
                    val found = (0 until data.length()).any { index ->
                        data.optJSONObject(index)?.optString("id") == modelId
                    }
                    if (found) ModelAvailability(AvailabilityState.AVAILABLE, "Модель найдена в каталоге провайдера.")
                    else ModelAvailability(AvailabilityState.UNAVAILABLE, "Модель не найдена в каталоге провайдера.")
                }
            } catch (error: Exception) {
                ModelAvailability(
                    AvailabilityState.UNKNOWN,
                    error.message?.take(180)?.let { "Не удалось связаться с API: $it" } ?: "Не удалось связаться с API."
                )
            }
        }
}
