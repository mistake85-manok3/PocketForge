package space.pocketforge.workspace

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import java.io.IOException

data class WorkspaceEntry(
    val name: String,
    val uri: Uri,
    val isDirectory: Boolean,
    val size: Long
)

class WorkspaceRepository(private val context: Context) {
    fun root(uri: Uri): DocumentFile? = DocumentFile.fromTreeUri(context, uri)

    fun list(directoryUri: Uri): List<WorkspaceEntry> {
        val directory = DocumentFile.fromTreeUri(context, directoryUri)
            ?: throw IOException("Не удалось открыть папку проекта.")
        if (!directory.isDirectory) throw IOException("Выбранный объект не является папкой.")
        return directory.listFiles()
            .filter { it.name != null && it.name != BACKUP_DIRECTORY }
            .sortedWith(compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name?.lowercase() })
            .map {
                WorkspaceEntry(
                    name = it.name ?: "Без имени",
                    uri = it.uri,
                    isDirectory = it.isDirectory,
                    size = it.length()
                )
            }
    }

    fun readText(fileUri: Uri, maxBytes: Int = MAX_EDITOR_BYTES): String {
        val file = DocumentFile.fromSingleUri(context, fileUri)
            ?: throw IOException("Не удалось открыть файл.")
        if (!file.isFile) throw IOException("Это не файл.")
        return readTextOf(file, maxBytes)
    }

    fun createTextFile(directoryUri: Uri, name: String, content: String = ""): Uri {
        val directory = DocumentFile.fromTreeUri(context, directoryUri)
            ?: throw IOException("Не удалось открыть папку.")
        if (!directory.isDirectory) throw IOException("Выбранный объект не является папкой.")
        return createIn(directory, name, content)
    }

    fun writeTextWithBackup(fileUri: Uri, parentUri: Uri, content: String) {
        val file = DocumentFile.fromSingleUri(context, fileUri)
            ?: throw IOException("Не удалось открыть файл.")
        if (!file.isFile) throw IOException("Это не файл.")
        val parent = DocumentFile.fromTreeUri(context, parentUri)
            ?: throw IOException("Не удалось определить папку файла.")
        writeIn(file, parent, content)
    }

    /** Удаляет файл, предварительно сохранив его содержимое в `.pocketforge-backups`. */
    fun deleteFileWithBackup(fileUri: Uri, parentUri: Uri) {
        val file = DocumentFile.fromSingleUri(context, fileUri)
            ?: throw IOException("Не удалось открыть файл.")
        if (!file.isFile) throw IOException("Это не файл.")
        val parent = DocumentFile.fromTreeUri(context, parentUri)
            ?: throw IOException("Не удалось определить папку файла.")
        deleteIn(file, parent)
    }

    /** Удаляет только пустую папку: непустые не трогаем, чтобы не потерять данные. */
    fun deleteEmptyDirectory(directoryUri: Uri) {
        val directory = DocumentFile.fromTreeUri(context, directoryUri)
            ?: throw IOException("Не удалось открыть папку.")
        if (!directory.isDirectory) throw IOException("Это не папка.")
        if (directory.listFiles().isNotEmpty()) {
            throw IOException("Папка не пуста: удали или перенеси вложенные файлы.")
        }
        if (!directory.delete()) throw IOException("Не удалось удалить папку.")
    }

    /**
     * Применяет подтверждённое предложение агента.
     * Возвращает короткое описание результата для журнала и сообщения пользователю.
     */
    fun applyProposal(rootUri: Uri, proposal: FileChangeProposal): String {
        val root = DocumentFile.fromTreeUri(context, rootUri)
            ?: throw IOException("Не удалось открыть папку проекта.")
        val segments = try {
            WorkspacePaths.segments(proposal.path)
        } catch (error: IllegalArgumentException) {
            throw IOException(error.message ?: "Некорректный путь.")
        }
        if (segments.isEmpty()) throw IOException("Не указан путь файла.")

        return when (proposal.kind) {
            FileChangeKind.CREATE -> {
                val parent = resolveDirectory(root, segments.dropLast(1), createMissing = true)
                val name = segments.last()
                if (parent.findFile(name) != null) throw IOException("Файл уже существует: ${proposal.path}")
                createIn(parent, name, proposal.newContent.orEmpty())
                "создан ${proposal.path}"
            }
            FileChangeKind.CREATE_DIRECTORY -> {
                val parent = resolveDirectory(root, segments.dropLast(1), createMissing = true)
                val name = segments.last()
                if (parent.findFile(name) != null) throw IOException("Папка уже существует: ${proposal.path}")
                createDirectoryIn(parent, name)
                "создана папка ${proposal.path}"
            }
            FileChangeKind.UPDATE -> {
                val parent = resolveDirectory(root, segments.dropLast(1))
                val name = segments.last()
                val file = parent.findFile(name) ?: throw IOException("Файл не найден: ${proposal.path}")
                if (!file.isFile) throw IOException("Это не файл: ${proposal.path}")
                val expected = proposal.originalContent
                    ?: throw IOException("Нет исходного состояния файла: ${proposal.path}")
                val current = readTextOf(file, MAX_EDITOR_BYTES)
                if (current != expected) {
                    throw IOException("Файл изменился после подготовки предложения: ${proposal.path}")
                }
                writeIn(file, parent, proposal.newContent.orEmpty())
                "изменён ${proposal.path}"
            }
            FileChangeKind.DELETE -> {
                val parent = resolveDirectory(root, segments.dropLast(1))
                val name = segments.last()
                val file = parent.findFile(name) ?: throw IOException("Файл не найден: ${proposal.path}")
                if (!file.isFile) throw IOException("Это не файл: ${proposal.path}")
                deleteIn(file, parent)
                "удалён ${proposal.path}"
            }
        }
    }

    /** Создаёт папку в выбранной вручную папке проекта (для экрана «Проект»). */
    fun createDirectory(directoryUri: Uri, name: String): Uri {
        val directory = DocumentFile.fromTreeUri(context, directoryUri)
            ?: throw IOException("Не удалось открыть папку.")
        if (!directory.isDirectory) throw IOException("Выбранный объект не является папкой.")
        return createDirectoryIn(directory, name)
    }

    /** Возвращает URI существующего файла проекта по относительному пути, если он есть. */
    fun uriOf(rootUri: Uri, path: String): Uri? {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return null
        val segments = try {
            WorkspacePaths.segments(path)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (segments.isEmpty()) return null
        val parent = try {
            resolveDirectory(root, segments.dropLast(1))
        } catch (_: IOException) {
            return null
        }
        val file = parent.findFile(segments.last()) ?: return null
        return if (file.isFile) file.uri else null
    }

    private fun resolveDirectory(
        root: DocumentFile,
        segments: List<String>,
        createMissing: Boolean = false
    ): DocumentFile {
        var current = root
        for (part in segments) {
            if (!current.isDirectory) throw IOException("Промежуточный элемент пути не является папкой.")
            val found = current.findFile(part)
            current = when {
                found != null -> found
                createMissing -> current.createDirectory(part)
                    ?: throw IOException("Не удалось создать папку $part.")
                else -> throw IOException("Папка не найдена: ${segments.joinToString("/")}")
            }
        }
        return current
    }

    private fun createDirectoryIn(directory: DocumentFile, name: String): Uri {
        val safeName = validateName(name)
        if (directory.findFile(safeName) != null) throw IOException("Объект с таким именем уже существует.")
        val created = directory.createDirectory(safeName)
            ?: throw IOException("Не удалось создать папку.")
        return created.uri
    }

    private fun createIn(directory: DocumentFile, name: String, content: String): Uri {
        val safeName = validateName(name)
        if (directory.findFile(safeName) != null) throw IOException("Файл с таким именем уже существует.")
        val created = directory.createFile("text/plain", safeName)
            ?: throw IOException("Не удалось создать файл.")
        // Провайдер может дописать расширение по MIME-типу (hello.py -> hello.py.txt),
        // поэтому имя приводится к запрошенному явно.
        val targetUri = if (created.name != safeName) {
            val renamed = DocumentsContract.renameDocument(context.contentResolver, created.uri, safeName)
            if (renamed == null) {
                runCatching { created.delete() }
                throw IOException("Провайдер не позволил создать файл с именем $safeName.")
            }
            renamed
        } else {
            created.uri
        }
        try {
            context.contentResolver.openOutputStream(targetUri, "wt")?.use {
                it.write(content.toByteArray(Charsets.UTF_8))
            } ?: throw IOException("Не удалось записать файл.")
        } catch (error: Exception) {
            runCatching { DocumentFile.fromSingleUri(context, targetUri)?.delete() }
            throw error
        }
        return targetUri
    }

    private fun writeIn(file: DocumentFile, parent: DocumentFile, content: String) {
        val original = context.contentResolver.openInputStream(file.uri)?.use { it.readBytes() }
            ?: throw IOException("Не удалось прочитать исходный файл.")
        backupInto(parent, file.name ?: "file", original)
        context.contentResolver.openOutputStream(file.uri, "wt")?.use {
            it.write(content.toByteArray(Charsets.UTF_8))
        } ?: throw IOException("Не удалось сохранить файл.")
    }

    private fun deleteIn(file: DocumentFile, parent: DocumentFile) {
        val original = context.contentResolver.openInputStream(file.uri)?.use { it.readBytes() }
            ?: throw IOException("Не удалось прочитать файл перед удалением.")
        backupInto(parent, file.name ?: "file", original)
        if (!file.delete()) throw IOException("Не удалось удалить файл.")
    }

    private fun readTextOf(file: DocumentFile, maxBytes: Int): String {
        if (file.length() > maxBytes) throw IOException("Файл слишком большой для встроенного редактора (лимит 2 МБ).")
        val bytes = context.contentResolver.openInputStream(file.uri)?.use { it.readBytes() }
            ?: throw IOException("Не удалось прочитать файл.")
        if (bytes.size > maxBytes) throw IOException("Файл слишком большой для встроенного редактора (лимит 2 МБ).")
        return bytes.toString(Charsets.UTF_8)
    }

    private fun backupInto(parent: DocumentFile, fileName: String, bytes: ByteArray) {
        val backupDirectory = parent.findFile(BACKUP_DIRECTORY)
            ?: parent.createDirectory(BACKUP_DIRECTORY)
            ?: throw IOException("Не удалось создать папку резервных копий.")
        val timestamp = System.currentTimeMillis()
        val backup = backupDirectory.createFile("application/octet-stream", "$fileName.$timestamp.bak")
            ?: throw IOException("Не удалось создать резервную копию.")
        context.contentResolver.openOutputStream(backup.uri, "wt")?.use { it.write(bytes) }
            ?: throw IOException("Не удалось записать резервную копию.")
    }

    private fun validateName(name: String): String {
        val value = name.trim()
        if (value.isBlank() || value == "." || value == ".." || value.contains("/") || value.contains("\\"))
            throw IOException("Укажи корректное имя файла без путей к папкам.")
        if (value.length > 120) throw IOException("Имя файла слишком длинное.")
        return value
    }

    private companion object {
        const val BACKUP_DIRECTORY = WorkspacePaths.BACKUP_DIRECTORY
        const val MAX_EDITOR_BYTES = 2 * 1024 * 1024
    }
}
