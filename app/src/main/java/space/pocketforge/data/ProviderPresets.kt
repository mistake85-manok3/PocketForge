package space.pocketforge.data

/** Модель, которую предлагает пресет провайдера. */
data class PresetModel(val id: String, val title: String)

/**
 * Готовый набор настроек подключения к провайдеру.
 *
 * [endpoints] сопоставляет протокол и адрес API: у одного провайдера диалекты
 * могут жить по разным путям. [protocol] — протокол по умолчанию.
 * Адрес и ID модели остаются редактируемыми.
 */
data class ProviderPreset(
    val id: String,
    val title: String,
    val protocol: String,
    val endpoints: Map<String, String>,
    val keyLabel: String,
    val hint: String,
    val models: List<PresetModel>
) {
    /** Адрес для выбранного протокола; `null`, если пресет его не описывает. */
    fun baseUrlFor(protocol: String): String? = endpoints[protocol]

    /** Адрес протокола по умолчанию — для показа и совместимости. */
    val baseUrl: String get() = endpoints[protocol] ?: endpoints.values.firstOrNull().orEmpty()
}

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
        endpoints = emptyMap(),
        keyLabel = "API-ключ",
        hint = "Любой OpenAI-совместимый API: введи адрес и ключ, протокол выбери ниже — список моделей загрузится сам.",
        models = emptyList()
    )

    /**
     * Официальный API DeepSeek. У двух протоколов разные пути:
     * OpenAI-совместимый живёт в корне, Anthropic Messages — в `/anthropic`.
     */
    val deepSeek = ProviderPreset(
        id = "deepseek",
        title = "DeepSeek",
        protocol = "openai",
        endpoints = mapOf(
            "openai" to "https://api.deepseek.com",
            "anthropic" to "https://api.deepseek.com/anthropic"
        ),
        keyLabel = "API-ключ DeepSeek",
        hint = "Официальный API DeepSeek. Протокол переключается ниже: OpenAI-совместимый или Anthropic Messages.",
        models = deepSeekModels
    )

    val all: List<ProviderPreset> = listOf(custom, deepSeek)

    /**
     * Пресет, которому принадлежит адрес API. Протокол намеренно не учитывается:
     * у одного провайдера может быть несколько диалектов по разным путям.
     * Если адрес не совпал с известным провайдером, это «Свой провайдер».
     */
    fun detect(baseUrl: String): ProviderPreset {
        val normalizedBaseUrl = normalize(baseUrl)
        if (normalizedBaseUrl.isEmpty()) return custom
        return all.firstOrNull { preset ->
            preset.id != CUSTOM_ID && preset.endpoints.values.any { normalize(it) == normalizedBaseUrl }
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

    /**
     * Адрес без завершающих служебных путей и в нижнем регистре — для сравнения пресетов.
     * Пользователь может вставить и `https://host`, и `https://host/v1`,
     * и полный endpoint `https://host/v1/chat/completions` — это один провайдер.
     */
    private fun normalize(baseUrl: String): String {
        var value = baseUrl.trim().lowercase().trimEnd('/')
        val suffixes = listOf("/v1/messages", "/v1/chat/completions", "/v1/models", "/v1")
        var changed = true
        while (changed) {
            changed = false
            for (suffix in suffixes) {
                if (value.endsWith(suffix)) {
                    value = value.removeSuffix(suffix).trimEnd('/')
                    changed = true
                }
            }
        }
        return value
    }
}
