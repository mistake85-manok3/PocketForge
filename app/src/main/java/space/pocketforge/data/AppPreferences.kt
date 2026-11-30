package space.pocketforge.data

import android.content.Context

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("app_preferences", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = prefs.getString("base_url", "https://api.freepay.space/v1") ?: "https://api.freepay.space/v1"
        set(value) { prefs.edit().putString("base_url", value.trim()).apply() }

    var modelId: String
        get() = prefs.getString("model_id", "") ?: ""
        set(value) { prefs.edit().putString("model_id", value.trim()).apply() }

    var protocol: String
        get() = prefs.getString("protocol", "openai") ?: "openai"
        set(value) { prefs.edit().putString("protocol", value).apply() }

    /** Режим агента: без него модель работает только как обычный чат. */
    var agentMode: Boolean
        get() = prefs.getBoolean("agent_mode", false)
        set(value) { prefs.edit().putBoolean("agent_mode", value).commit() }

    /**
     * Разрешение агенту применять изменения файлов без подтверждения.
     * По умолчанию выключено: включение означает, что агент меняет файлы сам.
     */
    var autoApplyAgentChanges: Boolean
        get() = prefs.getBoolean("agent_auto_apply", false)
        set(value) { prefs.edit().putBoolean("agent_auto_apply", value).commit() }
}
