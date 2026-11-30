package space.pocketforge.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderPresetsTest {

    @Test
    fun `определяет пресет DeepSeek Harness по сохранённым настройкам`() {
        val preset = ProviderPresets.detect("openai", "https://api.freepay.space/v1")
        assertEquals(ProviderPresets.deepSeekHarness, preset)
    }

    @Test
    fun `не зависит от завершающего слэша и регистра адреса`() {
        val preset = ProviderPresets.detect("openai", "  https://API.Freepay.Space/v1/  ")
        assertEquals(ProviderPresets.deepSeekHarness, preset)
    }

    @Test
    fun `отличает официальный DeepSeek от шлюза Freepay`() {
        val preset = ProviderPresets.detect("openai", "https://api.deepseek.com/v1")
        assertEquals(ProviderPresets.deepSeek, preset)
    }

    @Test
    fun `определяет Anthropic-пресет Freepay`() {
        val preset = ProviderPresets.detect("anthropic", "https://api.freepay.space")
        assertEquals(ProviderPresets.freepayAnthropic, preset)
    }

    @Test
    fun `возвращает null для своего адреса`() {
        assertNull(ProviderPresets.detect("openai", "https://example.com/v1"))
        assertNull(ProviderPresets.detect("openai", "https://api.freepay.space/v1/other"))
    }

    @Test
    fun `не меняет модель, если пресет её поддерживает`() {
        val preset = ProviderPresets.deepSeekHarness
        assertEquals("deepseek-flash", ProviderPresets.suggestModel(preset, "deepseek-flash"))
    }

    @Test
    fun `подставляет первую модель пресета вместо неподдерживаемой`() {
        val preset = ProviderPresets.deepSeekHarness
        assertEquals("deepseek-v4-pro", ProviderPresets.suggestModel(preset, "gpt-4o"))
        assertEquals("deepseek-v4-pro", ProviderPresets.suggestModel(preset, ""))
    }

    @Test
    fun `ручной режим сохраняет введённую модель`() {
        assertEquals("my-model", ProviderPresets.suggestModel(null, "my-model"))
    }

    @Test
    fun `определяет официальный DeepSeek по протоколу Messages`() {
        val preset = ProviderPresets.detect("anthropic", "https://api.deepseek.com")
        assertEquals(ProviderPresets.deepSeekMessages, preset)
    }

    @Test
    fun `модели harness совпадают с моделями официального DeepSeek`() {
        val expected = listOf("deepseek-v4-pro", "deepseek-flash")
        assertEquals(expected, ProviderPresets.deepSeekHarness.models.map { it.id })
        assertEquals(expected, ProviderPresets.deepSeek.models.map { it.id })
        assertEquals(expected, ProviderPresets.deepSeekMessages.models.map { it.id })
    }

    @Test
    fun `у пресетов нет одинаковых пар протокол плюс адрес`() {
        val keys = ProviderPresets.all.map { "${it.protocol} ${it.baseUrl.trimEnd('/').lowercase()}" }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(ProviderPresets.all.all { it.baseUrl.startsWith("https://") })
        assertTrue(ProviderPresets.all.all { it.protocol == "openai" || it.protocol == "anthropic" })
    }
}
