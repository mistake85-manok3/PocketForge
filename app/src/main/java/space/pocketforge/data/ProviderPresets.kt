package space.pocketforge.data

/** Модель, которую предлагает пресет провайдера. */
data class PresetModel(val id: String, val title: String)

/**
 * Готовый набор настроек подключения к провайдеру.
 *
 * Пресет не заменяет ручную настройку: адрес API и ID модели остаются
 * редактируемыми, а пресет лишь подставляет проверенные значения.
 */
data class ProviderPreset(
    val id: String,
    val title: String,
    val protocol: String,
    val baseUrl: String,
    val keyLabel: String,
    val hint: String,
    val models: List<PresetModel>
)

object ProviderPresets {
    private val deepSeekModels = listOf(
        PresetModel("deepseek-v4-pro", "DeepSeek-V4-Pro"),
        PresetModel("deepseek-flash", "DeepSeek-V4.1-Flash")
    )

    /** Пресет DeepSeek Harness: OpenAI-совместимый шлюз Freepay. */
    val deepSeekHarness = ProviderPreset(
        id = "deepseek-harness",
        title = "DeepSeek Harness",
        protocol = "openai",
        baseUrl = "https://api.freepay.space/v1",
        keyLabel = "API-ключ Freepay",
        hint = "OpenAI-совместимый шлюз, через который работает DeepSeek Harness",
        models = deepSeekModels
    )

    /** Официальный API DeepSeek, OpenAI-совместимый путь. */
    val deepSeek = ProviderPreset(
        id = "deepseek",
        title = "DeepSeek (OpenAI)",
        protocol = "openai",
        baseUrl = "https://api.deepseek.com/v1",
        keyLabel = "API-ключ DeepSeek",
        hint = "Официальный API DeepSeek, OpenAI-совместимый /chat/completions",
        models = deepSeekModels
    )

    /** Официальный API DeepSeek по протоколу Anthropic Messages. */
    val deepSeekMessages = ProviderPreset(
        id = "deepseek-messages",
        title = "DeepSeek (Messages)",
        protocol = "anthropic",
        baseUrl = "https://api.deepseek.com",
        keyLabel = "API-ключ DeepSeek",
        hint = "Официальный API DeepSeek по протоколу Anthropic Messages",
        models = deepSeekModels
    )

    /** Anthropic Messages API через шлюз Freepay. */
    val freepayAnthropic = ProviderPreset(
        id = "freepay-anthropic",
        title = "Freepay Anthropic",
        protocol = "anthropic",
        baseUrl = "https://api.freepay.space",
        keyLabel = "API-ключ Freepay",
        hint = "Anthropic Messages API через Freepay",
        models = emptyList()
    )

    val all: List<ProviderPreset> = listOf(deepSeekHarness, deepSeek, deepSeekMessages, freepayAnthropic)

    /**
     * Пресет, который соответствует сохранённым настройкам.
     * `null` означает, что пользователь задал адрес или протокол вручную.
     */
    fun detect(protocol: String, baseUrl: String): ProviderPreset? {
        val normalizedBaseUrl = normalize(baseUrl)
        return all.firstOrNull { preset ->
            preset.protocol == protocol && normalize(preset.baseUrl) == normalizedBaseUrl
        }
    }

    /**
     * Подбирает модель для пресета: сохраняет текущую, если она поддерживается,
     * иначе предлагает первую модель пресета. Ручной адрес не меняет выбор.
     */
    fun suggestModel(preset: ProviderPreset?, currentModel: String): String = when {
        preset == null -> currentModel
        preset.models.any { it.id == currentModel } -> currentModel
        else -> preset.models.firstOrNull()?.id ?: currentModel
    }

    /** Адрес без завершающего слэша в нижнем регистре — для сравнения пресетов. */
    private fun normalize(baseUrl: String): String = baseUrl.trim().trimEnd('/').lowercase()
}
