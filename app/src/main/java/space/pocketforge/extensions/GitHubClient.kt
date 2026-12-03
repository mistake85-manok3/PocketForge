package space.pocketforge.extensions

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GitHubRepository(
    val fullName: String,
    val description: String,
    val defaultBranch: String,
    val isPrivate: Boolean,
    val htmlUrl: String
)

data class GitHubFileEntry(
    val path: String,
    val type: String,
    val size: Long
)

data class GitHubBranch(
    val name: String,
    val commitSha: String,
    val protected: Boolean
)

data class GitHubCommit(
    val sha: String,
    val message: String,
    val author: String,
    val date: String,
    val url: String
)

data class GitHubFileSnapshot(
    val path: String,
    val content: String,
    val blobSha: String,
    val branch: String
)

data class GitHubWriteResult(
    val commitSha: String,
    val contentSha: String
)

data class GitHubPullRequestResult(
    val number: Int,
    val url: String,
    val title: String
)

/**
 * Чтение и подтверждённая запись через GitHub REST API. Ключ остаётся в приложении и никогда
 * не включается в аргументы/результаты инструментов, передаваемые модели.
 */
class GitHubClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun validateToken(token: String): String = withContext(Dispatchers.IO) {
        val user = requestJson(token, "/user")
        user.optString("login").takeIf { it.isNotBlank() }
            ?: throw IOException("GitHub не вернул имя пользователя.")
    }

    suspend fun listRepositories(token: String, page: Int = 1): List<GitHubRepository> =
        withContext(Dispatchers.IO) {
            requirePage(page)
            val array = requestArray(token, "/user/repos?per_page=100&page=$page&sort=updated")
            (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.toRepository() }
        }

    suspend fun getRepository(token: String, owner: String, repo: String): GitHubRepository =
        withContext(Dispatchers.IO) {
            val json = requestJson(token, repoPath(owner, repo))
            json.toRepository()
        }

    suspend fun listFiles(token: String, owner: String, repo: String, branch: String): List<GitHubFileEntry> =
        withContext(Dispatchers.IO) {
            val safeBranch = encodePathSegment(branch)
            val metadata = requestJson(token, repoPath(owner, repo))
            val defaultBranch = metadata.optString("default_branch").ifBlank { "main" }
            val selectedBranch = if (safeBranch.isBlank()) encodePathSegment(defaultBranch) else safeBranch
            val tree = requestJson(token, repoPath(owner, repo) + "/git/trees/$selectedBranch?recursive=1")
            val entries = tree.optJSONArray("tree") ?: JSONArray()
            (0 until entries.length()).mapNotNull { index ->
                val item = entries.optJSONObject(index) ?: return@mapNotNull null
                val path = item.optString("path")
                if (path.isBlank()) null else GitHubFileEntry(
                    path = path,
                    type = item.optString("type"),
                    size = item.optLong("size", 0L)
                )
            }
        }

    suspend fun readFile(token: String, owner: String, repo: String, path: String, ref: String): String =
        withContext(Dispatchers.IO) {
            requireSafeRepositoryPath(path)
            val url = repoPath(owner, repo) + "/contents/" + path.split('/').joinToString("/") { encodePathSegment(it) } +
                "?ref=" + encodeQuery(ref)
            val json = requestJson(token, url)
            if (json.optString("type") != "file") throw IOException("Указанный путь не является обычным файлом.")
            val encoded = json.optString("content").replace("\n", "")
            if (encoded.isBlank()) "" else try {
                String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                throw IOException("GitHub вернул файл в неподдерживаемом формате.")
            }
        }

    suspend fun searchCode(token: String, query: String, repository: String? = null, page: Int = 1): List<GitHubFileEntry> =
        withContext(Dispatchers.IO) {
            require(query.isNotBlank() && query.length <= 300) { "Укажи поисковый запрос длиной до 300 символов." }
            requirePage(page)
            val fullQuery = buildString {
                append(query.trim())
                repository?.takeIf { it.isNotBlank() }?.let {
                    require(it.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "Некорректное имя репозитория." }
                    append(" repo:").append(it)
                }
            }
            val json = requestJson(token, "/search/code?q=${encodeQuery(fullQuery)}&per_page=100&page=$page")
            val items = json.optJSONArray("items") ?: JSONArray()
            (0 until items.length()).mapNotNull { index ->
                val item = items.optJSONObject(index) ?: return@mapNotNull null
                val path = item.optString("path")
                if (path.isBlank()) null else GitHubFileEntry(path, "file", item.optLong("size", 0L))
            }
        }

    suspend fun listBranches(token: String, owner: String, repo: String, page: Int = 1): List<GitHubBranch> =
        withContext(Dispatchers.IO) {
            requirePage(page)
            val array = requestArray(token, repoPath(owner, repo) + "/branches?per_page=100&page=$page")
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val commit = item.optJSONObject("commit") ?: JSONObject()
                GitHubBranch(item.optString("name"), commit.optString("sha"), item.optBoolean("protected"))
            }
        }

    suspend fun listCommits(token: String, owner: String, repo: String, branch: String, page: Int = 1): List<GitHubCommit> =
        withContext(Dispatchers.IO) {
            requirePage(page)
            val url = repoPath(owner, repo) + "/commits?sha=${encodeQuery(branch)}&per_page=100&page=$page"
            val array = requestArray(token, url)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val commit = item.optJSONObject("commit") ?: JSONObject()
                val author = commit.optJSONObject("author") ?: JSONObject()
                GitHubCommit(
                    sha = item.optString("sha"),
                    message = commit.optString("message"),
                    author = author.optString("name"),
                    date = author.optString("date"),
                    url = item.optString("html_url")
                )
            }
        }


    /** Reads the current file content and blob SHA for optimistic concurrency checks. */
    suspend fun getFileSnapshot(token: String, owner: String, repo: String, path: String, ref: String): GitHubFileSnapshot =
        withContext(Dispatchers.IO) {
            requireSafeRepositoryPath(path)
            requireSafeRef(ref)
            val url = repoPath(owner, repo) + "/contents/" +
                path.split('/').joinToString("/") { encodePathSegment(it) } + "?ref=" + encodeQuery(ref)
            val json = requestJson(token, url)
            if (json.optString("type") != "file") throw IOException("Указанный путь не является обычным файлом.")
            if (json.optLong("size", 0L) > MAX_SNAPSHOT_BYTES) throw IOException("Файл слишком большой для безопасного просмотра и изменения через PocketForge (лимит 1 МБ).")
            val encoded = json.optString("content").replace("\n", "")
            val content = if (encoded.isBlank()) "" else try {
                String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                throw IOException("GitHub вернул файл в неподдерживаемом формате.")
            }
            val sha = json.optString("sha")
            if (sha.isBlank()) throw IOException("GitHub не вернул SHA файла; запись отменена.")
            GitHubFileSnapshot(path, content, sha, ref)
        }

    /** Creates a dedicated working branch from the current base branch head. */
    suspend fun createWorkingBranch(token: String, owner: String, repo: String, baseBranch: String, newBranch: String): String =
        withContext(Dispatchers.IO) {
            requireSafeRef(baseBranch)
            requireSafeBranchName(newBranch)
            val refJson = requestJson(token, repoPath(owner, repo) + "/git/ref/heads/" +
                baseBranch.split('/').joinToString("%2F") { encodePathSegment(it) })
            val baseSha = refJson.optJSONObject("object")?.optString("sha").orEmpty()
            if (baseSha.isBlank()) throw IOException("Не удалось получить SHA базовой ветки.")
            val body = JSONObject().put("ref", "refs/heads/$newBranch").put("sha", baseSha)
            mutateJson(token, "POST", repoPath(owner, repo) + "/git/refs", body)
            newBranch
        }

    /**
     * Writes one file only after explicit user approval. For updates, expectedBlobSha
     * must be the SHA captured when the proposal was prepared; GitHub rejects stale writes.
     */
    suspend fun applyApprovedFileChange(
        token: String,
        owner: String,
        repo: String,
        path: String,
        content: String,
        branch: String,
        expectedBlobSha: String?,
        commitMessage: String
    ): GitHubWriteResult = withContext(Dispatchers.IO) {
        requireSafeRepositoryPath(path)
        requireSafeBranchName(branch)
        require(content.length <= MAX_WRITE_CHARS) { "Файл превышает лимит записи PocketForge." }
        require(commitMessage.isNotBlank() && commitMessage.length <= 200) { "Некорректное сообщение коммита." }
        val payload = JSONObject()
            .put("message", commitMessage)
            .put("content", Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            .put("branch", branch)
        if (!expectedBlobSha.isNullOrBlank()) payload.put("sha", expectedBlobSha)
        val result = mutateJson(
            token, "PUT",
            repoPath(owner, repo) + "/contents/" +
                path.split('/').joinToString("/") { encodePathSegment(it) },
            payload
        )
        val commitSha = result.optJSONObject("commit")?.optString("sha").orEmpty()
        val contentSha = result.optJSONObject("content")?.optString("sha").orEmpty()
        if (commitSha.isBlank() || contentSha.isBlank()) {
            throw IOException("GitHub не подтвердил запись файла.")
        }
        GitHubWriteResult(commitSha, contentSha)
    }

    /** Creates a PR from a confirmed working branch; this is a separate approved action. */
    suspend fun createPullRequest(
        token: String,
        owner: String,
        repo: String,
        title: String,
        body: String,
        head: String,
        base: String,
        draft: Boolean = true
    ): GitHubPullRequestResult = withContext(Dispatchers.IO) {
        requireSafeBranchName(head)
        requireSafeRef(base)
        require(title.isNotBlank() && title.length <= 200) { "Некорректный заголовок Pull Request." }
        val payload = JSONObject()
            .put("title", title)
            .put("body", body.take(20_000))
            .put("head", head)
            .put("base", base)
            .put("draft", draft)
        val result = mutateJson(token, "POST", repoPath(owner, repo) + "/pulls", payload)
        val number = result.optInt("number")
        val url = result.optString("html_url")
        if (number <= 0 || url.isBlank()) throw IOException("GitHub не подтвердил создание Pull Request.")
        GitHubPullRequestResult(number, url, result.optString("title", title))
    }

    private fun mutateJson(token: String, method: String, path: String, payload: JSONObject): JSONObject {
        require(token.isNotBlank()) { "Сначала добавь GitHub-токен в настройках." }
        require(path.startsWith("/") && !path.startsWith("//")) { "Недопустимый путь GitHub API." }
        val request = Request.Builder()
            .url("https://api.github.com$path")
            .header("Authorization", "Bearer ${token.trim()}")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "PocketForge-Android")
            .method(method, okhttp3.RequestBody.create(
                "application/json; charset=utf-8".toMediaType(), payload.toString()
            ))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty().take(300)
                throw IOException(when (response.code) {
                    401 -> "GitHub отклонил токен. Проверь его в настройках."
                    403 -> "GitHub запретил запись: проверь Contents: write и лимит API. $detail"
                    404 -> "Репозиторий или ветка не найдены либо недоступны этому токену."
                    409, 422 -> "GitHub отклонил изменение (возможно, ветка или файл изменились). $detail"
                    else -> "Ошибка GitHub API при записи (${response.code}). $detail"
                })
            }
            return try { JSONObject(body) } catch (_: Exception) {
                throw IOException("GitHub вернул некорректный ответ после записи.")
            }
        }
    }

    private fun requireSafeRef(value: String) {
        require(value.isNotBlank() && value.length <= 200 &&
            !value.startsWith("-") && !value.contains("..") &&
            !value.contains("\\\\") && !value.any { it.isWhitespace() }) {
            "Некорректное имя ветки или ref."
        }
    }

    private fun requireSafeBranchName(value: String) {
        requireSafeRef(value)
        require(value.matches(Regex("[A-Za-z0-9._/-]+")) &&
            !value.startsWith("/") && !value.endsWith("/") &&
            !value.contains("//") && !value.contains("@{")) {
            "Некорректное имя рабочей ветки."
        }
    }

    companion object {
        const val MAX_WRITE_CHARS = 100_000
        const val MAX_SNAPSHOT_BYTES = 1_000_000
    }

    private fun requestJson(token: String, path: String): JSONObject {
        val response = request(token, path)
        return try { JSONObject(response) } catch (_: Exception) { throw IOException("GitHub вернул некорректный JSON.") }
    }

    private fun requestArray(token: String, path: String): JSONArray {
        val response = request(token, path)
        return try { JSONArray(response) } catch (_: Exception) { throw IOException("GitHub вернул некорректный список.") }
    }

    private fun request(token: String, path: String): String {
        require(token.isNotBlank()) { "Сначала добавь GitHub-токен в настройках." }
        require(path.startsWith("/") && !path.startsWith("//")) { "Недопустимый путь GitHub API." }
        val request = Request.Builder()
            .url("https://api.github.com$path")
            .header("Authorization", "Bearer ${token.trim()}")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "PocketForge-Android")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
                val safeDetail = detail.take(300)
                throw IOException(when (response.code) {
                    401 -> "GitHub отклонил токен. Проверь его в настройках."
                    403 -> "GitHub запретил запрос: проверь права токена или лимит API. $safeDetail"
                    404 -> "Репозиторий или файл не найден либо недоступен этому токену."
                    else -> "Ошибка GitHub API (${response.code}). $safeDetail"
                })
            }
            return body
        }
    }

    private fun JSONObject.toRepository() = GitHubRepository(
        fullName = optString("full_name"),
        description = optString("description"),
        defaultBranch = optString("default_branch"),
        isPrivate = optBoolean("private"),
        htmlUrl = optString("html_url")
    )

    private fun repoPath(owner: String, repo: String): String {
        require(owner.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) { "Некорректное имя владельца." }
        require(repo.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) { "Некорректное имя репозитория." }
        return "/repos/$owner/$repo"
    }

    private fun requireSafeRepositoryPath(path: String) {
        require(path.isNotBlank() && path.length <= 500 && !path.startsWith("/") &&
            !path.contains('\\') && path.split('/').none { it.isBlank() || it == "." || it == ".." }) {
            "Некорректный путь файла в репозитории."
        }
    }

    private fun requirePage(page: Int) { require(page in 1..100) { "Номер страницы должен быть от 1 до 100." } }
    private fun encodePathSegment(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    private fun encodeQuery(value: String) = URLEncoder.encode(value, "UTF-8")
}
