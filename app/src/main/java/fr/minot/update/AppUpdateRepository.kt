package fr.minot.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class UpdateAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String?,
)

data class AppRelease(
    val tagName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val asset: UpdateAsset?,
    /** Version de test : elle remplace la version installée et garde ses données. */
    val beta: Boolean = false,
)

class AppUpdateRepository(
    /** Le nouveau nom d’abord. L’ancien reste valable : GitHub y laisse une redirection. */
    private val names: List<String> = listOf("nnooiixx/groak", "nnooiixx/minot"),
    private val apiBaseUrl: String = "https://api.github.com",
) {
    /** [betas] cherche aussi parmi les préversions. À numéro égal, la version stable l’emporte. */
    suspend fun latestRelease(betas: Boolean = false): AppRelease? =
        if (betas) fetch("releases?per_page=30")?.let { newest(JSONArray(it)) } else fetch("releases/latest")?.let { parseRelease(JSONObject(it)) }

    internal fun newest(list: JSONArray): AppRelease? = (0 until list.length()).map { list.getJSONObject(it) }.filterNot { it.optBoolean("draft") }
        .map(::parseRelease).filter { it.asset != null }.mapNotNull { release -> VersionComparator.parse(release.tagName)?.let { it to release } }.maxByOrNull { it.first }?.second

    private suspend fun fetch(path: String): String? = names.firstNotNullOfOrNull { read(it, path) }

    private suspend fun read(repository: String, path: String): String? = withContext(Dispatchers.IO) {
        val connection = URL("$apiBaseUrl/repos/$repository/$path").openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        connection.setRequestProperty("User-Agent", "Groak-Android")
        try {
            when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_NOT_FOUND -> null
                in 200..299 -> connection.inputStream.bufferedReader().use { it.readText() }
                else -> throw IOException("GitHub a répondu HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseRelease(root: JSONObject): AppRelease {
        val tagName = root.optString("tag_name")
        require(tagName.isNotBlank()) { "La release GitHub ne contient pas de tag" }
        val assets = root.optJSONArray("assets") ?: JSONArray()
        val apkAssets = (0 until assets.length())
            .mapNotNull { index -> assets.optJSONObject(index) }
            .filter { it.optString("name").endsWith(".apk") }
        val apk = apkAssets.firstOrNull { it.optString("name") == APK_NAME }
            ?: apkAssets.singleOrNull()
        val asset = apk?.let { item ->
            val digest = item.optString("digest")
                .removePrefix("sha256:")
                .takeIf { it.matches(Regex("[0-9a-fA-F]{64}")) }
            UpdateAsset(
                name = item.optString("name"),
                downloadUrl = item.optString("browser_download_url"),
                sizeBytes = item.optLong("size"),
                sha256 = digest,
            )
        }
        return AppRelease(
            tagName = tagName,
            title = root.optString("name").ifBlank { tagName },
            notes = root.optString("body"),
            htmlUrl = root.optString("html_url").ifBlank {
                "https://github.com/${names.first()}/releases/tag/$tagName"
            },
            asset = asset,
            beta = root.optBoolean("prerelease"),
        )
    }

    companion object {
        const val APK_NAME = "minot-app.apk"
    }
}
