package com.takacam.pro.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val latestVersion: String,
    val tagName: String,
    val releaseName: String,
    val downloadUrl: String,
    val releasePageUrl: String,
    val releaseNotes: String
)

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(val currentVersion: String) : UpdateCheckState
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

/**
 * Lightweight, zero-tracking GitHub Releases update checker for Taka Cam.
 * Performs strictly read-only GET requests to public GitHub Releases API only.
 */
object UpdateChecker {

    const val RELEASES_API_URL = "https://api.github.com/repos/dalganteng1/taka-cam/releases/latest"
    const val RELEASES_PAGE_URL = "https://github.com/dalganteng1/taka-cam/releases/latest"

    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 5_000
    private const val MAX_RESPONSE_BYTES = 262_144

    suspend fun checkForUpdate(currentVersion: String): UpdateCheckState = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(RELEASES_API_URL)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "TakaCam/${normalizeVersion(currentVersion)}")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext UpdateCheckState.Error("Server GitHub merespons HTTP $code")
            }
            val body = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                var total = 0
                while (true) {
                    val read = reader.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_RESPONSE_BYTES) break
                    sb.append(buf, 0, read)
                }
                sb.toString()
            }
            val updateInfo = parseReleaseJson(body, currentVersion)
            if (updateInfo != null) {
                UpdateCheckState.UpdateAvailable(updateInfo)
            } else {
                UpdateCheckState.UpToDate(normalizeVersion(currentVersion))
            }
        } catch (_: Throwable) {
            UpdateCheckState.Error("Offline atau tidak bisa cek GitHub")
        } finally {
            connection?.disconnect()
        }
    }

    fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        val core = trimmed.substringBefore('-').substringBefore('+').trim()
        return core.ifEmpty { "0.0.0" }
    }

    /**
     * Compares two semantic version strings (e.g., "2.10.0" > "2.3.0").
     * Returns > 0 if [remote] is newer than [current], 0 if equal, < 0 if older.
     */
    fun compareSemver(remote: String, current: String): Int {
        val a = parseVersionParts(remote)
        val b = parseVersionParts(current)
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        return compareSemver(remoteTag, currentVersion) > 0
    }

    fun isTrustedDownloadUrl(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("https://github.com/dalganteng1/taka-cam/") ||
            trimmed.startsWith("https://objects.githubusercontent.com/") ||
            trimmed.startsWith("https://release-assets.githubusercontent.com/")
    }

    @Suppress("UNCHECKED_CAST")
    fun parseReleaseJson(jsonBody: String, currentVersion: String): AppUpdateInfo? {
        val root = MinimalJson.parse(jsonBody) as? Map<String, Any?> ?: return null
        if (root["draft"] == true || root["prerelease"] == true) return null

        val tagName = (root["tag_name"] as? String)?.trim().orEmpty()
        if (tagName.isEmpty() || !isNewerVersion(tagName, currentVersion)) return null

        val releaseName = (root["name"] as? String)?.trim().takeUnless { it.isNullOrEmpty() }
            ?: "Taka Cam $tagName"
        val rawHtmlUrl = (root["html_url"] as? String)?.trim().orEmpty()
        val releasePageUrl = if (isTrustedDownloadUrl(rawHtmlUrl)) rawHtmlUrl else RELEASES_PAGE_URL

        var apkDownloadUrl: String? = null
        val assets = root["assets"] as? List<Any?>
        if (assets != null) {
            for (item in assets) {
                val asset = item as? Map<String, Any?> ?: continue
                val assetName = (asset["name"] as? String).orEmpty()
                val browserUrl = (asset["browser_download_url"] as? String)?.trim().orEmpty()
                if (assetName.endsWith(".apk", ignoreCase = true) && isTrustedDownloadUrl(browserUrl)) {
                    apkDownloadUrl = browserUrl
                    break
                }
            }
        }

        val rawBody = (root["body"] as? String).orEmpty()
        val releaseNotes = summarizeReleaseNotes(rawBody)

        return AppUpdateInfo(
            latestVersion = normalizeVersion(tagName),
            tagName = tagName,
            releaseName = releaseName,
            downloadUrl = apkDownloadUrl ?: releasePageUrl,
            releasePageUrl = releasePageUrl,
            releaseNotes = releaseNotes
        )
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val norm = normalizeVersion(raw)
        return norm.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    private fun summarizeReleaseNotes(raw: String): String {
        val cleaned = raw
            .replace("\r\n", "\n")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("---") }
            .map { line ->
                line.removePrefix("### ")
                    .removePrefix("## ")
                    .removePrefix("# ")
                    .replace("**", "")
            }
            .take(6)
            .joinToString("\n")
        return if (cleaned.length > 320) {
            cleaned.take(317).trimEnd() + "..."
        } else {
            cleaned
        }
    }

    /**
     * Minimal RFC 8259 JSON parser (zero external dependencies, pure JVM & Android safe).
     */
    private class MinimalJson(private val input: String) {
        private var pos = 0

        companion object {
            fun parse(text: String): Any? {
                return try {
                    val parser = MinimalJson(text)
                    parser.skipWhitespace()
                    parser.readValue()
                } catch (_: Throwable) {
                    null
                }
            }
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) {
                pos++
            }
        }

        private fun readValue(): Any? {
            skipWhitespace()
            if (pos >= input.length) return null
            return when (input[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> readNumber()
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == '}') {
                pos++
                return map
            }
            while (pos < input.length) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                if (pos >= input.length || input[pos] != ':') throw IllegalArgumentException("Expected :")
                pos++
                val value = readValue()
                map[key] = value
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                } else if (pos < input.length && input[pos] == '}') {
                    pos++
                    break
                } else {
                    throw IllegalArgumentException("Expected , or }")
                }
            }
            return map
        }

        private fun readArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == ']') {
                pos++
                return list
            }
            while (pos < input.length) {
                list.add(readValue())
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                } else if (pos < input.length && input[pos] == ']') {
                    pos++
                    break
                } else {
                    throw IllegalArgumentException("Expected , or ]")
                }
            }
            return list
        }

        private fun readString(): String {
            if (pos >= input.length || input[pos] != '"') throw IllegalArgumentException("Expected \"")
            pos++
            val sb = StringBuilder()
            while (pos < input.length) {
                val c = input[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = input[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > input.length) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = input.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun readLiteral(token: String, value: Any?): Any? {
            if (!input.startsWith(token, pos)) throw IllegalArgumentException("Invalid token")
            pos += token.length
            return value
        }

        private fun readNumber(): Number {
            val start = pos
            while (pos < input.length && input[pos] in "0123456789+-eE.") {
                pos++
            }
            val numStr = input.substring(start, pos)
            if (numStr.isEmpty()) throw IllegalArgumentException("Invalid number")
            return numStr.toLongOrNull() ?: numStr.toDouble()
        }
    }
}
