package space.pocketforge.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class AvailabilityState { AVAILABLE, UNAVAILABLE, UNKNOWN }

data class ModelAvailability(val state: AvailabilityState, val message: String)

/** Каталог моделей, полученный от провайдера по адресу API и ключу. */
data class ModelCatalog(
    val models: List<String>,
    val message: String
) {
    val isEmpty: Boolean get() = models.isEmpty()
}

/**
 * Загружает каталог моделей у провайдера через OpenAI-совместимый `/v1/models`
 * и определяет доступность выбранной модели без повторного запроса.
 */
class ModelAvailabilityClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun fetchCatalog(baseUrl: String, apiKey: String): ModelCatalog =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) {
                return@withContext ModelCatalog(emptyList(), "Укажи API-ключ, чтобы загрузить модели.")
            }
            val candidates = catalogBases(baseUrl)
            if (candidates.isEmpty()) {
                return@withContext ModelCatalog(emptyList(), "Для загрузки моделей требуется HTTPS.")
            }

            var lastResult = ModelCatalog(emptyList(), "Не удалось загрузить каталог моделей.")
            for (base in candidates) {
                lastResult = loadFrom(base, apiKey)
                if (lastResult.models.isNotEmpty()) return@withContext lastResult
            }
            lastResult
        }

    /**
     * Где искать каталог. У Anthropic-диалекта своего каталога нет, поэтому
     * для адреса вида `https://host/anthropic` дополнительно проверяется корень.
     */
    private fun catalogBases(baseUrl: String): List<String> {
        val normalized = baseUrl.trim().trimEnd('/').removeSuffix("/v1").trimEnd('/')
        if (!normalized.startsWith("https://")) return emptyList()
        val bases = mutableListOf(normalized)
        if (normalized.endsWith("/anthropic")) {
            bases += normalized.removeSuffix("/anthropic").trimEnd('/')
        }
        return bases.filter { it.isNotBlank() }.distinct()
    }

    private fun loadFrom(normalizedBase: String, apiKey: String): ModelCatalog {
        val request = Request.Builder()
            .url("$normalizedBase/v1/models")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()

        return try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val message = when (response.code) {
                        401, 403 -> "Не удалось получить модели: проверь API-ключ или права доступа."
                        404 -> "Провайдер не предоставляет каталог моделей — впиши ID вручную."
                        else -> "Сервер не отдал список моделей (${response.code})."
                    }
                    return ModelCatalog(emptyList(), message)
                }
                val body = response.body?.string()
                    ?: return ModelCatalog(emptyList(), "Сервер вернул пустой ответ.")
                val ids = parseModelIds(body)
                if (ids.isEmpty()) {
                    ModelCatalog(emptyList(), "Каталог провайдера пуст — впиши ID модели вручную.")
                } else {
                    ModelCatalog(ids, "Загружено моделей: ${ids.size}.")
                }
            }
        } catch (error: Exception) {
            ModelCatalog(
                emptyList(),
                error.message?.take(180)?.let { "Не удалось связаться с API: $it" }
                    ?: "Не удалось связаться с API."
            )
        }
    }

    companion object {
        /** Разбирает ответ `/v1/models` в отсортированный список ID. */
        fun parseModelIds(body: String): List<String> {
            val data = try {
                JSONObject(body).optJSONArray("data")
            } catch (_: Exception) {
                null
            } ?: return emptyList()
            val ids = (0 until data.length()).mapNotNull { index ->
                data.optJSONObject(index)?.optString("id")?.takeIf { it.isNotBlank() }
            }
            return ids.distinct().sorted()
        }

        /**
         * Доступность модели по уже загруженному каталогу, без сетевого запроса.
         * Если каталог недоступен, но модель входит в известный список провайдера,
         * считаем её доступной и честно помечаем, что точная проверка невозможна.
         */
        fun resolve(
            catalog: ModelCatalog,
            modelId: String,
            knownModels: List<String> = emptyList()
        ): ModelAvailability = when {
            modelId.isBlank() -> ModelAvailability(AvailabilityState.UNKNOWN, "Модель не выбрана.")
            modelId in catalog.models -> ModelAvailability(AvailabilityState.AVAILABLE, "Модель доступна.")
            catalog.isEmpty && modelId in knownModels ->
                ModelAvailability(AvailabilityState.AVAILABLE, "Модель из списка провайдера; каталог недоступен.")
            catalog.isEmpty -> ModelAvailability(AvailabilityState.UNKNOWN, catalog.message)
            else -> ModelAvailability(AvailabilityState.UNAVAILABLE, "Модели нет в каталоге провайдера.")
        }
    }
}
