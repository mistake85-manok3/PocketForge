package space.pocketforge.agent

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.IOException

data class ToolExecutionResult(val tool: String, val path: String?, val content: String)

/** Executes only three bounded read operations inside the user's selected SAF tree. */
class WorkspaceToolExecutor(context: Context, rootUri: Uri) {
    private val resolver = context.contentResolver
    private val root = DocumentFile.fromTreeUri(context, rootUri)
        ?: throw IOException("Не удалось открыть папку проекта.")

    fun execute(tool: String, arguments: org.json.JSONObject): ToolExecutionResult = when (tool) {
        "list_files" -> {
            val path = arguments.optString("path", "")
            val directory = resolve(path)
            if (!directory.isDirectory) throw IOException("Указанный путь не является папкой.")
            val items = directory.listFiles()
                .filter { it.name != null && !it.name!!.startsWith(".") && it.name != ".pocketforge-backups" }
                .sortedWith(compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name?.lowercase().orEmpty() })
                .take(MAX_LIST_ITEMS)
                .map {
                    val name = it.name ?: "Без имени"
                    (if (it.isDirectory) "📁 " else "📄 ") + name +
                        if (it.isFile) " (" + it.length() + " байт)" else ""
                }
            ToolExecutionResult(tool, path, if (items.isEmpty()) "Папка пуста." else items.joinToString("\n"))
        }
        "read_file" -> {
            val path = arguments.optString("path", "").trim()
            if (path.isBlank()) throw IOException("Не указан путь к файлу.")
            val file = resolve(path)
            if (!file.isFile) throw IOException("Указанный путь не является файлом.")
            if (file.length() > MAX_FILE_BYTES) throw IOException("Файл превышает лимит чтения 256 КБ.")
            val bytes = resolver.openInputStream(file.uri)?.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_FILE_BYTES) throw IOException("Файл превышает лимит чтения 256 КБ.")
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            } ?: throw IOException("Не удалось прочитать файл.")
            if (bytes.any { it == 0.toByte() }) throw IOException("Похоже, это бинарный файл; чтение пропущено.")
            ToolExecutionResult(tool, path, bytes.toString(Charsets.UTF_8).take(MAX_FILE_CHARS))
        }
        "search_files" -> {
            val query = arguments.optString("query", "").trim()
            if (query.isBlank()) throw IOException("Для поиска укажи непустой запрос.")
            val startPath = arguments.optString("path", "")
            val start = resolve(startPath)
            if (!start.isDirectory) throw IOException("Папка для поиска не найдена.")
            val matches = mutableListOf<String>()
            var visited = 0
            fun scan(directory: DocumentFile, relative: String, depth: Int) {
                if (depth > MAX_SEARCH_DEPTH || visited >= MAX_SEARCH_FILES || matches.size >= MAX_MATCHES) return
                val children = try { directory.listFiles() } catch (_: Exception) { emptyArray<DocumentFile>() }
                for (child in children) {
                    if (visited >= MAX_SEARCH_FILES || matches.size >= MAX_MATCHES) break
                    val name = child.name ?: continue
                    if (name.startsWith(".") || name == ".pocketforge-backups") continue
                    val path = if (relative.isEmpty()) name else relative + "/" + name
                    if (name.contains(query, ignoreCase = true)) matches += "Имя: $path"
                    if (child.isDirectory) {
                        scan(child, path, depth + 1)
                    } else if (child.isFile && child.length() in 1..MAX_FILE_BYTES.toLong() && isTextCandidate(name)) {
                        visited++
                        try {
                            val bytes = resolver.openInputStream(child.uri)?.use { readBounded(it, MAX_FILE_BYTES + 1) } ?: byteArrayOf()
                            if (bytes.size <= MAX_FILE_BYTES && bytes.none { it == 0.toByte() }) {
                                bytes.toString(Charsets.UTF_8).lines().forEachIndexed { index, line ->
                                    if (line.contains(query, ignoreCase = true) && matches.size < MAX_MATCHES) {
                                        matches += path + ":" + (index + 1) + ": " + line.trim().take(240)
                                    }
                                }
                            }
                        } catch (_: Exception) { }
                    }
                }
            }
            scan(start, startPath, 0)
            val summary = "Проверено текстовых файлов: " + visited + ". Найдено совпадений: " + matches.size + "."
            ToolExecutionResult(tool, startPath, summary + if (matches.isEmpty()) "\nСовпадений нет." else "\n" + matches.joinToString("\n"))
        }
        else -> throw IOException("Неизвестный инструмент. Разрешены только list_files, read_file и search_files.")
    }

    private fun resolve(rawPath: String): DocumentFile {
        val normalized = rawPath.trim().replace('\\', '/').trim('/')
        if (normalized.isEmpty()) return root
        val parts = normalized.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." || it.startsWith(".") }) throw IOException("Скрытые и служебные файлы недоступны агенту.")
        var current = root
        for (part in parts) {
            if (!current.isDirectory) throw IOException("Промежуточный элемент пути не является папкой.")
            current = current.findFile(part) ?: throw IOException("Путь не найден: $rawPath")
        }
        return current
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > limit) return output.toByteArray() + ByteArray(1)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun isTextCandidate(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in TEXT_EXTENSIONS

    private companion object {
        const val MAX_LIST_ITEMS = 200
        const val MAX_FILE_BYTES = 256 * 1024
        const val MAX_FILE_CHARS = 120_000
        const val MAX_SEARCH_FILES = 100
        const val MAX_SEARCH_DEPTH = 5
        const val MAX_MATCHES = 30
        val TEXT_EXTENSIONS = setOf(
            "kt", "kts", "java", "xml", "json", "md", "txt", "gradle", "properties",
            "yml", "yaml", "toml", "html", "css", "js", "ts", "tsx", "jsx", "py",
            "rs", "c", "h", "cpp", "hpp", "cs", "go", "swift", "sh", "bat", "ps1",
            "sql", "csv", "gitignore", "editorconfig", "config", "ini"
        )
    }
}
