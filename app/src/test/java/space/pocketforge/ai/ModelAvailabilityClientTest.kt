package space.pocketforge.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelAvailabilityClientTest {

    private val catalog = ModelCatalog(
        models = listOf("deepseek-flash", "deepseek-v4-pro"),
        message = "Загружено моделей: 2."
    )

    @Test
    fun `модель из каталога считается доступной`() {
        val result = ModelAvailabilityClient.resolve(catalog, "deepseek-v4-pro")
        assertEquals(AvailabilityState.AVAILABLE, result.state)
    }

    @Test
    fun `модель вне каталога считается недоступной`() {
        val result = ModelAvailabilityClient.resolve(catalog, "gpt-4o")
        assertEquals(AvailabilityState.UNAVAILABLE, result.state)
    }

    @Test
    fun `пустая модель даёт состояние неизвестно`() {
        val result = ModelAvailabilityClient.resolve(catalog, "  ")
        assertEquals(AvailabilityState.UNKNOWN, result.state)
    }

    @Test
    fun `без каталога состояние неизвестно и берётся сообщение каталога`() {
        val empty = ModelCatalog(emptyList(), "Провайдер не предоставляет каталог моделей.")
        val result = ModelAvailabilityClient.resolve(empty, "deepseek-v4-pro")
        assertEquals(AvailabilityState.UNKNOWN, result.state)
        assertEquals("Провайдер не предоставляет каталог моделей.", result.message)
    }

    @Test
    fun `модель из списка провайдера доступна даже без каталога`() {
        val empty = ModelCatalog(emptyList(), "Провайдер не предоставляет каталог моделей.")
        val result = ModelAvailabilityClient.resolve(
            empty, "deepseek-flash", listOf("deepseek-v4-pro", "deepseek-flash")
        )
        assertEquals(AvailabilityState.AVAILABLE, result.state)
    }

    @Test
    fun `модель вне списка провайдера без каталога остаётся неизвестной`() {
        val empty = ModelCatalog(emptyList(), "Провайдер не предоставляет каталог моделей.")
        val result = ModelAvailabilityClient.resolve(empty, "gpt-4o", listOf("deepseek-flash"))
        assertEquals(AvailabilityState.UNKNOWN, result.state)
    }

    @Test
    fun `каталог без моделей распознаётся как пустой`() {
        assertTrue(ModelCatalog(emptyList(), "").isEmpty)
        assertTrue(!catalog.isEmpty)
    }
}

