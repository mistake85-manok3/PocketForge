package space.pocketforge.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderPresetsTest {

    @Test
    fun `любой неизвестный адрес считается своим провайдером`() {
        val preset = ProviderPresets.detect("https://example.com/v1")
        assertEquals(ProviderPresets.custom, preset)
        assertEquals(ProviderPresets.CUSTOM_ID, preset.id)
    }

    @Test
    fun `пустой адрес тоже означает своего провайдера`() {
        assertEquals(ProviderPresets.custom, ProviderPresets.detect(""))
        assertEquals(ProviderPresets.custom, ProviderPresets.detect("   "))
    }

    @Test
    fun `свой провайдер не навязывает ни адрес, ни модели`() {
        assertTrue(ProviderPresets.custom.models.isEmpty())
        assertTrue(ProviderPresets.custom.endpoints.isEmpty())
        assertNull(ProviderPresets.custom.baseUrlFor("openai"))
        assertEquals("my-model", ProviderPresets.suggestModel(ProviderPresets.custom, "my-model"))
        assertEquals("", ProviderPresets.suggestModel(ProviderPresets.custom, ""))
    }

    @Test
    fun `у DeepSeek один пресет на два протокола`() {
        assertEquals("https://api.deepseek.com", ProviderPresets.deepSeek.baseUrlFor("openai"))
        assertEquals("https://api.deepseek.com/anthropic", ProviderPresets.deepSeek.baseUrlFor("anthropic"))
        assertEquals(2, ProviderPresets.deepSeek.endpoints.size)
    }

    @Test
    fun `оба адреса DeepSeek узнаются как один провайдер`() {
        assertEquals(ProviderPresets.deepSeek, ProviderPresets.detect("https://api.deepseek.com"))
        assertEquals(ProviderPresets.deepSeek, ProviderPresets.detect("https://api.deepseek.com/v1"))
        assertEquals(ProviderPresets.deepSeek, ProviderPresets.detect("https://api.deepseek.com/anthropic"))
        assertEquals(ProviderPresets.deepSeek, ProviderPresets.detect("https://api.deepseek.com/anthropic/v1/messages"))
    }

    @Test
    fun `адрес DeepSeek не зависит от регистра и пробелов`() {
        assertEquals(ProviderPresets.deepSeek, ProviderPresets.detect("  HTTPS://API.DeepSeek.com/V1  "))
        assertEquals(ProviderPresets.deepSeek, ProviderPresets.detect("  HTTPS://API.DeepSeek.com/Anthropic/  "))
    }

    @Test
    fun `подставляет первую модель пресета вместо неподдерживаемой`() {
        val preset = ProviderPresets.deepSeek
        assertEquals("deepseek-v4-pro", ProviderPresets.suggestModel(preset, "gpt-4o"))
        assertEquals("deepseek-v4-pro", ProviderPresets.suggestModel(preset, ""))
        assertEquals("deepseek-flash", ProviderPresets.suggestModel(preset, "deepseek-flash"))
    }

    @Test
    fun `пресет DeepSeek предлагает модели из каталога`() {
        assertEquals(
            listOf("deepseek-v4-pro", "deepseek-flash"),
            ProviderPresets.deepSeek.models.map { it.id }
        )
    }

    @Test
    fun `свой провайдер идёт первым, адреса не дублируются`() {
        assertEquals(ProviderPresets.custom, ProviderPresets.all.first())
        val urls = ProviderPresets.all
            .filter { it.id != ProviderPresets.CUSTOM_ID }
            .flatMap { it.endpoints.values }
            .map { it.trim().lowercase().trimEnd('/').removeSuffix("/v1").trimEnd('/') }
        assertEquals(urls.size, urls.toSet().size)
        assertTrue(urls.isNotEmpty())
        assertTrue(urls.all { it.startsWith("https://") })
        assertTrue(ProviderPresets.all.all { it.endpoints.keys.all { key -> key == "openai" || key == "anthropic" } })
    }
}
