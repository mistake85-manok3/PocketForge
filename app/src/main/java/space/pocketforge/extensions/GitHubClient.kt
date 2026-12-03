package space.pocketforge.extensions

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

/**
 * Только чтение GitHub REST API. Ключ остаётся в приложении и никогда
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
