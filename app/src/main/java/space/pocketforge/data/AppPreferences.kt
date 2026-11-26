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
}
