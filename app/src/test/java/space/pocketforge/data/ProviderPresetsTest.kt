package space.pocketforge.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderPresetsTest {

    @Test
    fun `любой неизвестный адрес считается своим провайдером`() {
        val preset = ProviderPresets.detect("openai", "https://example.com/v1")
        assertEquals(ProviderPresets.custom, preset)
        assertEquals(ProviderPresets.CUSTOM_ID, preset.id)
    }

    @Test
    fun `пустой адрес тоже означает своего провайдера`() {
        assertEquals(ProviderPresets.custom, ProviderPresets.detect("openai", ""))
        assertEquals(ProviderPresets.custom, ProviderPresets.detect("anthropic", "   "))
    }

    @Test
    fun `свой провайдер не навязывает модели`() {
        assertTrue(ProviderPresets.custom.models.isEmpty())
        assertTrue(ProviderPresets.custom.baseUrl.isEmpty())
        assertEquals("my-model", ProviderPresets.suggestModel(ProviderPresets.custom, "my-model"))
        assertEquals("", ProviderPresets.suggestModel(ProviderPresets.custom, ""))
    }

    @Test
    fun `определяет официальный DeepSeek по OpenAI-пути`() {
        val preset = ProviderPresets.detect("openai", "https://api.deepseek.com/v1")
        assertEquals(ProviderPresets.deepSeek, preset)
    }

    @Test
    fun `определяет официальный DeepSeek по протоколу Messages`() {
        val preset = ProviderPresets.detect("anthropic", "https://api.deepseek.com")
        assertEquals(ProviderPresets.deepSeekMessages, preset)
    }

    @Test
    fun `не зависит от завершающего слэша и регистра адреса`() {
        val preset = ProviderPresets.detect("openai", "  https://API.DeepSeek.com/v1/  ")
        assertEquals(ProviderPresets.deepSeek, preset)
    }

    @Test
    fun `тот же адрес с другим протоколом не считается пресетом`() {
        val preset = ProviderPresets.detect("anthropic", "https://api.deepseek.com/v1")
        assertEquals(ProviderPresets.custom, preset)
    }

    @Test
    fun `подставляет первую модель пресета вместо неподдерживаемой`() {
        val preset = ProviderPresets.deepSeek
        assertEquals("deepseek-v4-pro", ProviderPresets.suggestModel(preset, "gpt-4o"))
        assertEquals("deepseek-v4-pro", ProviderPresets.suggestModel(preset, ""))
        assertEquals("deepseek-flash", ProviderPresets.suggestModel(preset, "deepseek-flash"))
    }

    @Test
    fun `модели известных пресетов совпадают с каталогом DeepSeek`() {
        val expected = listOf("deepseek-v4-pro", "deepseek-flash")
        assertEquals(expected, ProviderPresets.deepSeek.models.map { it.id })
        assertEquals(expected, ProviderPresets.deepSeekMessages.models.map { it.id })
    }

    @Test
    fun `свой провайдер идёт первым и не дублирует адреса`() {
        assertEquals(ProviderPresets.custom, ProviderPresets.all.first())
        val keys = ProviderPresets.all
            .filter { it.id != ProviderPresets.CUSTOM_ID }
            .map { "${it.protocol} ${it.baseUrl.trimEnd('/').lowercase()}" }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.isNotEmpty())
        keys.forEach { assertNotEquals("", it.trim()) }
        assertTrue(ProviderPresets.all.all { it.baseUrl.isEmpty() || it.baseUrl.startsWith("https://") })
        assertTrue(ProviderPresets.all.all { it.protocol == "openai" || it.protocol == "anthropic" })
    }
}
