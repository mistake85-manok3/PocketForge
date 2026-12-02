package space.pocketforge.workspace

/** Вид изменения, которое предлагает агент. */
enum class FileChangeKind { CREATE, UPDATE, DELETE, CREATE_DIRECTORY }

/**
 * Предложение изменения файла. Пока пользователь не подтвердил, файл не тронут:
 * агент только описывает, что собирается сделать.
 */
data class FileChangeProposal(
    val kind: FileChangeKind,
    val path: String,
    val newContent: String? = null,
    val originalContent: String? = null
) {
    val title: String
        get() = when (kind) {
            FileChangeKind.CREATE -> "Создать"
            FileChangeKind.UPDATE -> "Изменить"
            FileChangeKind.DELETE -> "Удалить"
            FileChangeKind.CREATE_DIRECTORY -> "Создать папку"
        }
}

/** Проверка и разбор относительных путей проекта. Чистая логика, покрыта тестами. */
object WorkspacePaths {
    const val BACKUP_DIRECTORY = ".pocketforge-backups"

    /**
     * Разбирает относительный путь на сегменты.
     * Бросает [IllegalArgumentException] на пустые, скрытые и выходящие за корень пути.
     */
    fun segments(raw: String): List<String> {
        val normalized = raw.trim().replace('\\', '/').trim('/')
        if (normalized.isEmpty()) return emptyList()
        val parts = normalized.split('/')
        parts.forEach { part ->
            require(part.isNotBlank()) { "Пустой сегмент пути." }
            require(part != "." && part != "..") { "Путь не может выходить за корень проекта." }
            require(!part.startsWith(".")) { "Скрытые и служебные пути недоступны." }
        }
        return parts
    }

    /** Проверяет путь без исключений — удобно для диалогов и тестов. */
    fun isValid(raw: String): Boolean = try {
        segments(raw)
        true
    } catch (_: IllegalArgumentException) {
        false
    }

    /** Имя файла из пути; для корня — пустая строка. */
    fun fileName(raw: String): String = segments(raw).lastOrNull().orEmpty()

    /** Родительский путь без имени файла; для файла в корне — пустая строка. */
    fun parentPath(raw: String): String = segments(raw).dropLast(1).joinToString("/")
}
