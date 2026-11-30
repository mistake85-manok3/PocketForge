package space.pocketforge.workspace

import android.content.Context
import android.net.Uri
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

    fun readText(fileUri: Uri, maxBytes: Int = 2 * 1024 * 1024): String {
        val file = DocumentFile.fromSingleUri(context, fileUri)
            ?: throw IOException("Не удалось открыть файл.")
        if (!file.isFile) throw IOException("Это не файл.")
        if (file.length() > maxBytes) throw IOException("Файл слишком большой для встроенного редактора (лимит 2 МБ).")
        val bytes = context.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
            ?: throw IOException("Не удалось прочитать файл.")
        if (bytes.size > maxBytes) throw IOException("Файл слишком большой для встроенного редактора (лимит 2 МБ).")
        return bytes.toString(Charsets.UTF_8)
    }

    fun createTextFile(directoryUri: Uri, name: String, content: String = ""): Uri {
        val safeName = validateName(name)
        val directory = DocumentFile.fromTreeUri(context, directoryUri)
            ?: throw IOException("Не удалось открыть папку.")
        if (!directory.isDirectory) throw IOException("Выбранный объект не является папкой.")
        if (directory.findFile(safeName) != null) throw IOException("Файл с таким именем уже существует.")
        val created = directory.createFile("text/plain", safeName)
            ?: throw IOException("Не удалось создать файл.")
        try {
            context.contentResolver.openOutputStream(created.uri, "wt")?.use {
                it.write(content.toByteArray(Charsets.UTF_8))
            } ?: throw IOException("Не удалось записать файл.")
        } catch (error: Exception) {
            created.delete()
            throw error
        }
        return created.uri
    }

    fun writeTextWithBackup(fileUri: Uri, parentUri: Uri, content: String) {
        val file = DocumentFile.fromSingleUri(context, fileUri)
            ?: throw IOException("Не удалось открыть файл.")
        if (!file.isFile) throw IOException("Это не файл.")
        val parent = DocumentFile.fromTreeUri(context, parentUri)
            ?: throw IOException("Не удалось определить папку файла.")
        val original = context.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
            ?: throw IOException("Не удалось прочитать исходный файл.")
        backupInto(parent, file.name ?: "file", original)
        context.contentResolver.openOutputStream(fileUri, "wt")?.use {
            it.write(content.toByteArray(Charsets.UTF_8))
        } ?: throw IOException("Не удалось сохранить файл.")
    }

    /** Удаляет файл, предварительно сохранив его содержимое в `.pocketforge-backups`. */
    fun deleteFileWithBackup(fileUri: Uri, parentUri: Uri) {
        val file = DocumentFile.fromSingleUri(context, fileUri)
            ?: throw IOException("Не удалось открыть файл.")
        if (!file.isFile) throw IOException("Это не файл.")
        val parent = DocumentFile.fromTreeUri(context, parentUri)
            ?: throw IOException("Не удалось определить папку файла.")
        val original = context.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
            ?: throw IOException("Не удалось прочитать файл перед удалением.")
        backupInto(parent, file.name ?: "file", original)
        if (!file.delete()) throw IOException("Не удалось удалить файл.")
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
        const val BACKUP_DIRECTORY = ".pocketforge-backups"
    }
}
