package com.ridersense.luky

import java.net.HttpURLConnection
import java.net.URL

/**
 * Comprobación de la última versión publicada en GitHub.
 * Se llama siempre desde un hilo de trabajo y lee releases y etiquetas.
 */
object UpdateChecker {

    const val REPOSITORY = "LCJ355/RiderSense-Luky"
    const val RELEASES_PAGE = "https://github.com/LCJ355/RiderSense-Luky/releases"
    const val LATEST_RELEASE_PAGE = "https://github.com/LCJ355/RiderSense-Luky/releases/latest"
    const val APK_FOLDER = "https://github.com/LCJ355/RiderSense-Luky/tree/main/APKs"
    const val ISSUES_PAGE = "https://github.com/LCJ355/RiderSense-Luky/issues/new"
    private const val API_ROOT = "https://api.github.com/repos/$REPOSITORY"
    private const val RELEASES_API = "$API_ROOT/releases"
    private const val TAGS_API = "$API_ROOT/tags"
    private const val TIMEOUT_MS = 6_000

    sealed class Status {
        data class Available(val tag: String, val url: String) : Status()
        data object UpToDate : Status()
        data object NoReleases : Status()
        data class Failed(val detail: String) : Status()
    }

    /** Bloqueante: llamar siempre desde un hilo de trabajo. */
    fun check(currentVersion: String): Status =
        runCatching { request(currentVersion) }
            .getOrElse { Status.Failed(it.message?.take(80) ?: "sin conexión") }

    private fun request(currentVersion: String): Status {
        val releases = get(RELEASES_API)
        if (releases.code !in 200..299) return Status.Failed("HTTP ${releases.code}")
        val fromReleases = jsonObjects(releases.body)
            .mapNotNull { body ->
                val tag = jsonString(body, "tag_name") ?: return@mapNotNull null
                tag to (apkUrl(body) ?: jsonString(body, "html_url") ?: RELEASES_PAGE)
            }
        val tags = get(TAGS_API)
        if (tags.code !in 200..299) return Status.Failed("HTTP ${tags.code}")
        val newest = newestOf(fromReleases, tagNames(tags.body)) ?: return Status.NoReleases
        return evaluate(currentVersion, newest.first, newest.second)
    }

    internal fun newestOf(
        releases: List<Pair<String, String>>,
        tags: List<String>
    ): Pair<String, String>? {
        val byTag = LinkedHashMap<String, String>()
        releases.forEach { (tag, url) -> byTag[tag] = url }
        tags.forEach { tag -> byTag.putIfAbsent(tag, APK_FOLDER) }
        return byTag.entries
            .filter { versionNumbers(it.key).isNotEmpty() }
            .maxWithOrNull { first, second -> compareVersions(first.key, second.key) }
            ?.let { it.key to it.value }
    }

    internal fun tagNames(body: String): List<String> =
        Regex("\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(body)
            .map { it.groupValues[1] }
            .toList()

    private fun evaluate(currentVersion: String, tag: String, url: String): Status =
        if (isNewer(currentVersion, tag)) Status.Available(tag, url) else Status.UpToDate

    fun isNewer(current: String, published: String): Boolean {
        if (versionNumbers(published).isEmpty()) return false
        return compareVersions(published, current) > 0
    }

    private fun compareVersions(first: String, second: String): Int {
        val left = versionNumbers(first)
        val right = versionNumbers(second)
        for (index in 0 until maxOf(left.size, right.size)) {
            val difference = left.getOrElse(index) { 0 } - right.getOrElse(index) { 0 }
            if (difference != 0) return difference
        }
        return 0
    }

    private class Response(val code: Int, val body: String)

    private fun get(address: String): Response {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "RiderSense-Luky")
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return Response(code, body)
        } finally {
            connection.disconnect()
        }
    }

    internal fun jsonString(body: String, field: String): String? {
        val pattern = Regex("\"" + Regex.escape(field) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        return pattern.find(body)?.groupValues?.getOrNull(1)
    }

    internal fun jsonObjects(array: String): List<String> {
        val objects = mutableListOf<String>()
        var depth = 0
        var start = -1
        var insideString = false
        var escaped = false
        for (index in array.indices) {
            val char = array[index]
            if (insideString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> insideString = false
                }
                continue
            }
            when (char) {
                '"' -> insideString = true
                '{' -> {
                    if (depth == 0) start = index
                    depth++
                }
                '}' -> {
                    depth--
                    if (depth == 0 && start >= 0) {
                        objects += array.substring(start, index + 1)
                        start = -1
                    }
                }
            }
        }
        return objects
    }

    internal fun apkUrl(body: String): String? =
        Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]+?\\.apk)\"", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.getOrNull(1)

    private fun versionNumbers(value: String): List<Int> {
        val trimmed = value.trim().dropWhile { !it.isDigit() }
        if (trimmed.isEmpty()) return emptyList()
        return trimmed.split('.')
            .mapNotNull { part -> part.takeWhile(Char::isDigit).toIntOrNull() }
    }
}
