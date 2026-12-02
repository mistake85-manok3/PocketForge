package space.pocketforge.agent

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import space.pocketforge.workspace.DeckSlide
import space.pocketforge.workspace.FileChangeKind
import space.pocketforge.workspace.FileChangeProposal
import space.pocketforge.workspace.PresentationBuilder
import space.pocketforge.workspace.WorkspacePaths
import java.io.IOException

data class ToolExecutionResult(
    val tool: String,
    val path: String?,
    val content: String,
    val proposal: FileChangeProposal? = null
)

/**
 * Выполняет ограниченные операции внутри выбранной пользователем SAF-папки.
 *
 * Инструменты чтения выполняются сразу. Инструменты записи не меняют файлы:
 * они формируют [FileChangeProposal], который применяется только после
 * подтверждения пользователем.
 */
class WorkspaceToolExecutor(context: Context, rootUri: Uri) {
    private val resolver = context.contentResolver
    private val root = DocumentFile.fromTreeUri(context, rootUri)
        ?: throw IOException("Не удалось открыть папку проекта.")

    fun execute(tool: String, arguments: JSONObject): ToolExecutionResult = when (tool) {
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
            val bytes = resolver.openInputStream(file.uri)?.use { readBounded(it, MAX_FILE_BYTES) }
                ?: throw IOException("Не удалось прочитать файл.")
            if (bytes.any { it == 0.toByte() }) throw IOException("Похоже, это бинарный файл; чтение пропущено.")
            ToolExecutionResult(tool, path, bytes.toString(Charsets.UTF_8).take(MAX_FILE_CHARS))
        }
        "search_files" -> searchFiles(arguments)
        "create_file" -> proposeCreate(arguments)
        "create_presentation" -> proposePresentation(arguments)
        "create_directory" -> proposeCreateDirectory(arguments)
        "update_file" -> proposeUpdate(arguments)
        "delete_file" -> proposeDelete(arguments)
        else -> throw IOException(
            "Неизвестный инструмент. Разрешены list_files, read_file, search_files, create_file, create_presentation, create_directory, update_file и delete_file."
        )
    }

    /**
     * Собирает HTML-презентацию из структурированного описания слайдов.
     * Модель присылает только содержание, вёрстку формирует приложение.
     */
    private fun proposePresentation(arguments: JSONObject): ToolExecutionResult {
        val title = arguments.optString("title", "").trim()
        if (title.isBlank()) throw IOException("Укажи заголовок презентации.")
        val subtitle = arguments.optString("subtitle", "").trim()
        val rawSlides = arguments.optJSONArray("slides")
            ?: throw IOException("Для презентации нужен массив slides.")
        if (rawSlides.length() == 0) throw IOException("Добавь хотя бы один слайд.")

        val slides = (0 until rawSlides.length()).mapNotNull { index ->
            val item = rawSlides.optJSONObject(index) ?: return@mapNotNull null
            val heading = item.optString("heading", "").trim()
            if (heading.isBlank()) return@mapNotNull null
            val bullets = mutableListOf<String>()
            item.optJSONArray("bullets")?.let { array ->
                for (bulletIndex in 0 until array.length()) {
                    val value = array.optString(bulletIndex, "").trim()
                    if (value.isNotEmpty()) bullets += value
                }
            }
            DeckSlide(
                kicker = item.optString("kicker", "").trim(),
                heading = heading,
                text = item.optString("text", "").trim(),
                bullets = bullets
            )
        }
        if (slides.isEmpty()) throw IOException("Не удалось разобрать слайды: у каждого должен быть heading.")

        val requestedPath = arguments.optString("path", "").trim()
        val path = normalizeDeckPath(requestedPath, title)
        if (findExisting(path) != null) throw IOException("Файл уже существует: $path")

        val html = PresentationBuilder.build(title, subtitle, slides)
        if (html.length > MAX_WRITE_CHARS) {
            throw IOException("Презентация слишком большая: сократи число слайдов.")
        }

        val proposal = FileChangeProposal(FileChangeKind.CREATE, path, newContent = html)
        return ToolExecutionResult(
            "create_presentation", path,
            "Создано предложение: HTML-презентация «$title» на ${slides.size} слайдов, файл $path. Файл ещё НЕ создан — он появится после подтверждения пользователем. После подтверждения файл открывается в браузере телефона.",
            proposal
        )
    }

    /** Путь презентации: всегда внутри папки проекта и всегда с расширением .html. */
    private fun normalizeDeckPath(rawPath: String, title: String): String {
        val fallback = "presentations/" + title.lowercase()
            .replace(Regex("[^a-zа-я0-9]+"), "-")
            .trim('-')
            .take(40)
            .ifBlank { "presentation" } + ".html"
        var value = rawPath.ifBlank { fallback }.replace('\\', '/').trim('/')
        if (!value.endsWith(".html", ignoreCase = true)) value += ".html"
        val segments = segmentsOf(value)
        if (segments.isEmpty()) throw IOException("Некорректный путь презентации.")
        return segments.joinToString("/")
    }

    private fun proposeCreate(arguments: JSONObject): ToolExecutionResult {
        val path = arguments.optString("path", "").trim()
        val content = arguments.optString("content", "")
        if (path.isBlank()) throw IOException("Укажи путь нового файла.")
        if (content.length > MAX_WRITE_CHARS) {
            throw IOException("Содержимое больше лимита ${MAX_WRITE_CHARS / 1000} тыс. символов.")
        }
        val segments = segmentsOf(path)
        if (segments.isEmpty()) throw IOException("Укажи имя файла.")
        if (findExisting(path) != null) throw IOException("Объект с таким именем уже существует: $path")
        val proposal = FileChangeProposal(FileChangeKind.CREATE, path, newContent = content)
        return ToolExecutionResult(
            "create_file", path,
            "Создано предложение создать файл $path. Файл ещё НЕ создан: он появится только после подтверждения пользователем. Недостающие папки в пути будут созданы автоматически. Не утверждай, что файл уже существует.",
            proposal
        )
    }

    private fun proposeCreateDirectory(arguments: JSONObject): ToolExecutionResult {
        val path = arguments.optString("path", "").trim()
        if (path.isBlank()) throw IOException("Укажи путь новой папки.")
        val segments = segmentsOf(path)
        if (segments.isEmpty()) throw IOException("Укажи имя папки.")
        if (findExisting(path) != null) throw IOException("Объект с таким именем уже существует: $path")
        val proposal = FileChangeProposal(FileChangeKind.CREATE_DIRECTORY, path)
        return ToolExecutionResult(
            "create_directory", path,
            "Создано предложение создать папку $path. Папка ещё НЕ создана: она появится только после подтверждения пользователем. Вложенные пути создаются вместе с ней.",
            proposal
        )
    }

    private fun proposeUpdate(arguments: JSONObject): ToolExecutionResult {
        val path = arguments.optString("path", "").trim()
        val content = arguments.optString("content", "")
        if (path.isBlank()) throw IOException("Укажи путь файла.")
        if (content.length > MAX_WRITE_CHARS) {
            throw IOException("Содержимое больше лимита ${MAX_WRITE_CHARS / 1000} тыс. символов.")
        }
        val file = resolve(path)
        if (!file.isFile) throw IOException("Указанный путь не является файлом.")
        val original = readTextOf(file)
        if (original == content) throw IOException("Предложенное содержимое совпадает с текущим: файл $path.")
        val proposal = FileChangeProposal(FileChangeKind.UPDATE, path, newContent = content, originalContent = original)
        return ToolExecutionResult(
            "update_file", path,
            "Создано предложение изменить файл $path. Файл ещё НЕ изменён: изменение применится только после подтверждения пользователем.",
            proposal
        )
    }

    private fun proposeDelete(arguments: JSONObject): ToolExecutionResult {
        val path = arguments.optString("path", "").trim()
        if (path.isBlank()) throw IOException("Укажи путь файла.")
        val file = resolve(path)
        if (!file.isFile) throw IOException("Указанный путь не является файлом.")
        val proposal = FileChangeProposal(FileChangeKind.DELETE, path)
        return ToolExecutionResult(
            "delete_file", path,
            "Создано предложение удалить файл $path. Файл ещё НЕ удалён: удаление применится только после подтверждения пользователем.",
            proposal
        )
    }

    private fun segmentsOf(path: String): List<String> = try {
        WorkspacePaths.segments(path)
    } catch (error: IllegalArgumentException) {
        throw IOException(error.message ?: "Некорректный путь.")
    }

    /** Возвращает существующий объект по пути; null, если путь или промежуточные папки отсутствуют. */
    private fun findExisting(rawPath: String): DocumentFile? {
        val parts = segmentsOf(rawPath)
        if (parts.isEmpty()) return root
        var current = root
        for (part in parts) {
            if (!current.isDirectory) return null
            current = current.findFile(part) ?: return null
        }
        return current
    }

    private fun resolveDirectory(segments: List<String>): DocumentFile {
        var current = root
        for (part in segments) {
            if (!current.isDirectory) throw IOException("Промежуточный элемент пути не является папкой.")
            current = current.findFile(part)
                ?: throw IOException("Папка не найдена: ${segments.joinToString("/")}")
        }
        return current
    }

    private fun readTextOf(file: DocumentFile): String {
        if (file.length() > MAX_FILE_BYTES) throw IOException("Файл превышает лимит 256 КБ.")
        val bytes = resolver.openInputStream(file.uri)?.use { readBounded(it, MAX_FILE_BYTES) }
            ?: throw IOException("Не удалось прочитать файл.")
        if (bytes.any { it == 0.toByte() }) throw IOException("Похоже, это бинарный файл; изменение пропущено.")
        return bytes.toString(Charsets.UTF_8)
    }

    private fun searchFiles(arguments: JSONObject): ToolExecutionResult {
        val query = arguments.optString("query", "").trim()
        if (query.isBlank()) throw IOException("Для поиска укажи непустой запрос.")
        val startPath = arguments.optString("path", "")
        val start = resolve(startPath)
        if (!start.isDirectory) throw IOException("Папка для поиска не найдена.")

        val offset = arguments.optInt("offset", 0).coerceAtLeast(0)
        val pageSize = arguments.optInt("page_size", DEFAULT_PAGE_SIZE).coerceIn(1, MAX_PAGE_SIZE)
        val matches = mutableListOf<String>()
        var filesDiscovered = 0
        var filesChecked = 0
        var textFilesChecked = 0
        var filesSkippedBinary = 0
        var filesSkippedLarge = 0
        var filesNotScannedAfterLimit = 0
        var filesUnreadable = 0
        var directoriesUnreadable = 0
        var directoriesBeyondDepth = 0
        var bytesRead = 0L
        var scanLimitReached = false

        fun scan(directory: DocumentFile, relative: String, depth: Int) {
            val children = try {
                directory.listFiles().sortedWith(
                    compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name?.lowercase().orEmpty() }
                )
            } catch (_: Exception) {
                directoriesUnreadable++
                return
            }
            for (child in children) {
                val name = child.name ?: continue
                if (name.startsWith(".") || name == ".pocketforge-backups") continue
                val path = if (relative.isEmpty()) name else "$relative/$name"

                if (!scanLimitReached && name.contains(query, ignoreCase = true)) {
                    matches += "Имя: $path"
                    if (matches.size >= MAX_TOTAL_MATCHES) scanLimitReached = true
                }

                if (child.isDirectory) {
                    if (depth >= MAX_SEARCH_DEPTH) {
                        directoriesBeyondDepth++
                    } else {
                        scan(child, path, depth + 1)
                    }
                } else if (child.isFile) {
                    filesDiscovered++
                    if (scanLimitReached) {
                        filesNotScannedAfterLimit++
                        continue
                    }
                    val fileSize = child.length()
                    if (fileSize > MAX_FILE_BYTES) {
                        filesSkippedLarge++
                        continue
                    }
                    if (filesChecked >= MAX_SEARCH_FILES || bytesRead + fileSize > MAX_TOTAL_BYTES) {
                        scanLimitReached = true
                        filesNotScannedAfterLimit++
                        continue
                    }
                    try {
                        val bytes = resolver.openInputStream(child.uri)?.use { readBounded(it, MAX_FILE_BYTES) }
                            ?: throw IOException("Поток недоступен")
                        bytesRead += bytes.size
                        filesChecked++
                        val text = decodeTextOrNull(bytes)
                        if (text == null) {
                            filesSkippedBinary++
                        } else {
                            textFilesChecked++
                            text.lineSequence().forEachIndexed { index, line ->
                                if (!scanLimitReached && line.contains(query, ignoreCase = true)) {
                                    matches += "$path:${index + 1}: ${line.trim().take(MAX_LINE_CHARS)}"
                                    if (matches.size >= MAX_TOTAL_MATCHES) scanLimitReached = true
                                }
                            }
                        }
                    } catch (_: Exception) {
                        filesUnreadable++
                    }
                    if (bytesRead >= MAX_TOTAL_BYTES) scanLimitReached = true
                }
            }
        }

        scan(start, startPath, 0)
        val total = matches.size
        val page = matches.drop(offset).take(pageSize)
        val nextOffset = offset + page.size
        val hasMore = nextOffset < total
        val traversalComplete = directoriesBeyondDepth == 0 && directoriesUnreadable == 0
        val contentSearchComplete = traversalComplete && !scanLimitReached &&
            filesUnreadable == 0 && filesSkippedLarge == 0
        val result = JSONObject()
            .put("query", query)
            .put("path", startPath)
            .put("case_sensitive", false)
            .put("offset", offset)
            .put("page_size", pageSize)
            .put("returned", page.size)
            .put("matches_found_in_scan", total)
            .put("next_offset", if (hasMore) nextOffset else JSONObject.NULL)
            .put("has_more", hasMore)
            .put("scan_complete", traversalComplete)
            .put("content_search_complete", contentSearchComplete)
            .put("files_discovered", filesDiscovered)
            .put("files_checked", filesChecked)
            .put("text_files_checked", textFilesChecked)
            .put("files_skipped_binary", filesSkippedBinary)
            .put("files_skipped_too_large", filesSkippedLarge)
            .put("files_not_scanned_after_limit", filesNotScannedAfterLimit)
            .put("files_unreadable", filesUnreadable)
            .put("directories_unreadable", directoriesUnreadable)
            .put("directories_beyond_depth_limit", directoriesBeyondDepth)
            .put("bytes_read", bytesRead)
            .put("scan_limit_reached", scanLimitReached)
            .put("matches", JSONArray(page))
        return ToolExecutionResult("search_files", startPath, result.toString(2))
    }

    /** Returns decoded text for UTF-8/UTF-16 files; null means binary or invalid text encoding. */
    private fun decodeTextOrNull(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return ""
        val charset = when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return try {
            val decoder = charset.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            val decoded = decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
            if (decoded.contains('\u0000')) null else decoded
        } catch (_: java.nio.charset.CharacterCodingException) {
            null
        }
    }

    private fun resolve(rawPath: String): DocumentFile {
        val parts = segmentsOf(rawPath)
        if (parts.isEmpty()) return root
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
            if (total > limit) throw IOException("Файл превысил лимит чтения.")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun isTextCandidate(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in TEXT_EXTENSIONS

    private companion object {
        const val MAX_LIST_ITEMS = 200
        const val MAX_FILE_BYTES = 256 * 1024
        const val MAX_FILE_CHARS = 120_000
        const val MAX_WRITE_CHARS = 100_000
        const val MAX_SEARCH_FILES = 1_000
        const val MAX_SEARCH_DEPTH = 12
        const val MAX_TOTAL_BYTES = 64L * 1024 * 1024
        const val MAX_TOTAL_MATCHES = 5_000
        const val DEFAULT_PAGE_SIZE = 20
        const val MAX_PAGE_SIZE = 30
        const val MAX_LINE_CHARS = 350
        val TEXT_EXTENSIONS = setOf(
            "kt", "kts", "java", "xml", "json", "md", "txt", "gradle", "properties",
            "yml", "yaml", "toml", "html", "css", "js", "ts", "tsx", "jsx", "py",
            "rs", "c", "h", "cpp", "hpp", "cs", "go", "swift", "sh", "bat", "ps1",
            "sql", "csv", "gitignore", "editorconfig", "config", "ini"
        )
    }
}
