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
    const val CUSTOM_ID = "custom"

    private val deepSeekModels = listOf(
        PresetModel("deepseek-v4-pro", "DeepSeek-V4-Pro"),
        PresetModel("deepseek-flash", "DeepSeek-V4.1-Flash")
    )

    /**
     * Любой провайдер: пользователь сам вводит адрес и ключ,
     * а список моделей приходит из его каталога.
     */
    val custom = ProviderPreset(
        id = CUSTOM_ID,
        title = "Свой провайдер",
        protocol = "openai",
        baseUrl = "",
        keyLabel = "API-ключ",
        hint = "Любой OpenAI-совместимый API: введи адрес и ключ — список моделей загрузится сам.",
        models = emptyList()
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

    val all: List<ProviderPreset> = listOf(custom, deepSeek, deepSeekMessages)

    /**
     * Пресет, который соответствует сохранённым настройкам.
     * Если адрес и протокол не совпали с известным провайдером, это «Свой провайдер».
     */
    fun detect(protocol: String, baseUrl: String): ProviderPreset {
        val normalizedBaseUrl = normalize(baseUrl)
        if (normalizedBaseUrl.isEmpty()) return custom
        return all.firstOrNull { preset ->
            preset.id != CUSTOM_ID &&
                preset.protocol == protocol &&
                normalize(preset.baseUrl) == normalizedBaseUrl
        } ?: custom
    }

    /**
     * Подбирает модель для пресета: сохраняет текущую, если она поддерживается,
     * иначе предлагает первую модель пресета. У «Своего провайдера» моделей нет,
     * поэтому выбор остаётся за каталогом и пользователем.
     */
    fun suggestModel(preset: ProviderPreset?, currentModel: String): String = when {
        preset == null -> currentModel
        preset.models.any { it.id == currentModel } -> currentModel
        else -> preset.models.firstOrNull()?.id ?: currentModel
    }

    /** Адрес без завершающего слэша в нижнем регистре — для сравнения пресетов. */
    private fun normalize(baseUrl: String): String = baseUrl.trim().trimEnd('/').lowercase()
}
