package com.musicpip.app.data

import android.util.Log
import com.musicpip.app.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val versionName: String,
    val releaseUrl: String,
    val apkUrl: String?,
    val notes: String
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object NoReleases : UpdateCheckResult
    data class Failure(val message: String) : UpdateCheckResult
}

object UpdateChecker {

    private const val REPO = "Stezkoy/musicpip"
    private const val API_BASE = "https://api.github.com/repos/$REPO"
    private const val RELEASES_URL = "https://github.com/$REPO/releases"
    private const val TAGS_URL = "https://github.com/$REPO/tags"
    private const val TIMEOUT_MS = 10_000

    fun check(currentVersion: String = BuildConfig.VERSION_NAME): UpdateCheckResult {
        return try {
            val release = fetchLatestRelease()
            if (release != null) {
                val version = normalizeVersion(
                    release.optString("tag_name").ifBlank { release.optString("name") }
                )
                if (version.isBlank()) {
                    return UpdateCheckResult.Failure("Empty release version")
                }
                if (isNewer(version, currentVersion)) {
                    UpdateCheckResult.Available(
                        UpdateInfo(
                            versionName = version,
                            releaseUrl = release.optString("html_url").ifBlank { RELEASES_URL },
                            apkUrl = findApkUrl(release.optJSONArray("assets")),
                            notes = if (release.isNull("body")) {
                                ""
                            } else {
                                release.optString("body").trim()
                            }
                        )
                    )
                } else {
                    UpdateCheckResult.UpToDate
                }
            } else {
                val tag = fetchLatestTag()
                when {
                    tag == null -> UpdateCheckResult.NoReleases
                    isNewer(tag, currentVersion) -> UpdateCheckResult.Available(
                        UpdateInfo(
                            versionName = normalizeVersion(tag),
                            releaseUrl = TAGS_URL,
                            apkUrl = null,
                            notes = ""
                        )
                    )
                    else -> UpdateCheckResult.UpToDate
                }
            }
        } catch (e: Exception) {
            Log.w("UpdateChecker", "Update check failed", e)
            UpdateCheckResult.Failure(e.message ?: e.javaClass.simpleName)
        }
    }

    internal fun compareVersions(left: String, right: String): Int {
        val leftParts = parseVersion(left)
        val rightParts = parseVersion(right)
        if (leftParts == null || rightParts == null) {
            return normalizeVersion(left).compareTo(normalizeVersion(right), ignoreCase = true)
        }
        val size = maxOf(leftParts.size, rightParts.size)
        for (index in 0 until size) {
            val leftPart = leftParts.getOrElse(index) { 0 }
            val rightPart = rightParts.getOrElse(index) { 0 }
            if (leftPart != rightPart) return leftPart.compareTo(rightPart)
        }
        return 0
    }

    internal fun isNewer(latest: String, current: String): Boolean =
        compareVersions(latest, current) > 0

    internal fun normalizeVersion(value: String): String =
        value.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('+')
            .trim()

    private fun fetchLatestRelease(): JSONObject? {
        val response = request("$API_BASE/releases/latest")
        if (response.code == HttpURLConnection.HTTP_OK) {
            return JSONObject(response.body)
        }
        if (response.code != HttpURLConnection.HTTP_NOT_FOUND) {
            throw IOException("GitHub HTTP ${response.code}")
        }
        val listResponse = request("$API_BASE/releases?per_page=10")
        if (listResponse.code == HttpURLConnection.HTTP_NOT_FOUND) return null
        if (listResponse.code != HttpURLConnection.HTTP_OK) {
            throw IOException("GitHub HTTP ${listResponse.code}")
        }
        val releases = JSONArray(listResponse.body)
        for (index in 0 until releases.length()) {
            val release = releases.optJSONObject(index) ?: continue
            if (!release.optBoolean("draft", false)) return release
        }
        return null
    }

    private fun fetchLatestTag(): String? {
        val response = request("$API_BASE/tags?per_page=100")
        if (response.code == HttpURLConnection.HTTP_NOT_FOUND) return null
        if (response.code != HttpURLConnection.HTTP_OK) {
            throw IOException("GitHub HTTP ${response.code}")
        }
        val tags = JSONArray(response.body)
        var latest: String? = null
        for (index in 0 until tags.length()) {
            val tag = tags.optJSONObject(index)?.optString("name")?.trim().orEmpty()
            if (tag.isBlank()) continue
            if (latest == null || compareVersions(tag, latest) > 0) {
                latest = tag
            }
        }
        return latest
    }

    private fun findApkUrl(assets: JSONArray?): String? {
        if (assets == null) return null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            val url = asset.optString("browser_download_url")
            if (url.isNotBlank()) return url
        }
        return null
    }

    private fun parseVersion(value: String): List<Int>? {
        val clean = normalizeVersion(value)
            .substringBefore('-')
            .trim()
        if (clean.isBlank()) return null
        val parts = clean.split('.')
        val numbers = ArrayList<Int>(parts.size)
        for (part in parts) {
            numbers += part.toIntOrNull() ?: return null
        }
        return numbers
    }

    private fun request(url: String): Response {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "MusicPIP/${BuildConfig.VERSION_NAME}")
        }
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            Response(code, body)
        } finally {
            connection.disconnect()
        }
    }

    private data class Response(val code: Int, val body: String)
}
