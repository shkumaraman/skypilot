package com.example.network

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class WebSearchResult(
    val title: String,
    val url: String,
    val snippet: String,
    val source: String
)

class WebSearchClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    suspend fun search(query: String, maxResults: Int = DEFAULT_MAX_RESULTS): Result<List<WebSearchResult>> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Enter a search query."))
            }
            val limit = maxResults.coerceIn(1, 10)
            val ddgError = runCatching { fetchDuckDuckGoLite(trimmed, limit) }
            val ddgResults = ddgError.getOrNull().orEmpty()
            if (ddgResults.isNotEmpty()) {
                return@withContext Result.success(ddgResults)
            }
            val wikiAttempt = runCatching { fetchWikipediaSearch(trimmed, limit) }
            val wikiResults = wikiAttempt.getOrNull().orEmpty()
            if (wikiResults.isNotEmpty()) {
                return@withContext Result.success(wikiResults)
            }
            val cause = ddgError.exceptionOrNull() ?: wikiAttempt.exceptionOrNull()
            Result.failure(cause ?: IllegalStateException("No search results found for \"$trimmed\"."))
        }

    suspend fun readUrl(rawUrl: String, maxChars: Int = DEFAULT_MAX_PAGE_CHARS): Result<String> =
        withContext(Dispatchers.IO) {
            val validationError = validatePublicHttpUrl(rawUrl)
            if (validationError != null) {
                return@withContext Result.failure(IllegalArgumentException(validationError))
            }
            val cleanUrl = rawUrl.trim()
            runCatching {
                val request = Request.Builder()
                    .url(cleanUrl)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html,text/plain;q=0.9,*/*;q=0.5")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code} reading webpage.")
                    }
                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    if (contentType.isNotEmpty() &&
                        !contentType.contains("text/") &&
                        !contentType.contains("json") &&
                        !contentType.contains("xml")
                    ) {
                        throw IllegalStateException("Unsupported content type: $contentType")
                    }
                    val rawBody = readCappedBody(response.body?.byteStream())
                    extractReadableText(rawBody, maxChars.coerceIn(400, 4000))
                }
            }
        }

    private fun fetchDuckDuckGoLite(query: String, maxResults: Int): List<WebSearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://lite.duckduckgo.com/lite/?q=$encoded")
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9,hi;q=0.8")
            .build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("DuckDuckGo HTTP ${response.code}")
            }
            readCappedBody(response.body?.byteStream())
        }
        return parseDuckDuckGoLiteHtml(html, maxResults)
    }

    private fun fetchWikipediaSearch(query: String, maxResults: Int): List<WebSearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=$maxResults&format=json&utf8=1"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "SkyPilotAndroid/1.0 (in-app search)")
            .header("Accept", "application/json")
            .build()
        val body = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Wikipedia HTTP ${response.code}")
            }
            readCappedBody(response.body?.byteStream())
        }
        return parseWikipediaJson(body, maxResults)
    }

    private fun readCappedBody(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (total < MAX_RESPONSE_BYTES) {
            val remaining = MAX_RESPONSE_BYTES - total
            val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
        private const val MAX_RESPONSE_BYTES = 512 * 1024
        private const val DEFAULT_MAX_RESULTS = 5
        private const val DEFAULT_MAX_PAGE_CHARS = 2400

        private val DDG_ANCHOR_REGEX = Regex(
            """<a\b([^>]*)>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val HREF_ATTR_REGEX = Regex(
            """\bhref\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        private val RESULT_LINK_CLASS_REGEX = Regex(
            """\bclass\s*=\s*["'][^"']*\bresult-link\b[^"']*["']""",
            RegexOption.IGNORE_CASE
        )
        private val DDG_SNIPPET_REGEX = Regex(
            """<td[^>]*class\s*=\s*["'][^"']*result-snippet[^"']*["'][^>]*>(.*?)</td>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val TITLE_TAG_REGEX = Regex(
            """<title[^>]*>(.*?)</title>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val REMOVE_BLOCK_REGEX = Regex(
            """<(script|style|noscript|svg|head)\b[^>]*>.*?</\1>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val HTML_COMMENT_REGEX = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val NUMERIC_ENTITY_REGEX = Pattern.compile("""&#(x?[0-9a-fA-F]+);""")

        internal fun parseDuckDuckGoLiteHtml(html: String, maxResults: Int): List<WebSearchResult> {
            val links = DDG_ANCHOR_REGEX.findAll(html)
                .filter { RESULT_LINK_CLASS_REGEX.containsMatchIn(it.groupValues[1]) }
                .toList()
            val snippets = DDG_SNIPPET_REGEX.findAll(html).toList()
            val results = mutableListOf<WebSearchResult>()
            for ((index, match) in links.withIndex()) {
                if (results.size >= maxResults) break
                val rawHref = HREF_ATTR_REGEX.find(match.groupValues[1])
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.let(::decodeHtmlEntities)
                    ?.trim()
                    .orEmpty()
                val resolvedUrl = unwrapDuckDuckGoUrl(rawHref)
                if (!resolvedUrl.startsWith("http://", ignoreCase = true) &&
                    !resolvedUrl.startsWith("https://", ignoreCase = true)
                ) {
                    continue
                }
                val title = cleanHtmlText(match.groupValues[2])
                if (title.isBlank()) continue
                val snippet = snippets.getOrNull(index)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.let(::cleanHtmlText)
                    .orEmpty()
                results.add(
                    WebSearchResult(
                        title = title,
                        url = resolvedUrl,
                        snippet = snippet.take(280),
                        source = "DuckDuckGo"
                    )
                )
            }
            return results
        }

        internal fun parseWikipediaJson(json: String, maxResults: Int): List<WebSearchResult> {
            if (json.isBlank()) return emptyList()
            val moshi = Moshi.Builder().build()
            val adapter = moshi.adapter<Map<String, Any?>>(
                Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
            )
            val root = runCatching { adapter.fromJson(json) }.getOrNull() ?: return emptyList()
            val queryObj = root["query"] as? Map<*, *> ?: return emptyList()
            val items = queryObj["search"] as? List<*> ?: return emptyList()
            return items.mapNotNull { entry ->
                val map = entry as? Map<*, *> ?: return@mapNotNull null
                val title = map["title"]?.toString()?.trim().orEmpty()
                if (title.isEmpty()) return@mapNotNull null
                val snippet = cleanHtmlText(map["snippet"]?.toString().orEmpty())
                val pageUrl = "https://en.wikipedia.org/wiki/${URLEncoder.encode(title.replace(' ', '_'), "UTF-8")}"
                WebSearchResult(
                    title = title,
                    url = pageUrl,
                    snippet = snippet.take(280),
                    source = "Wikipedia"
                )
            }.take(maxResults)
        }

        internal fun unwrapDuckDuckGoUrl(rawHref: String): String {
            val normalized = when {
                rawHref.startsWith("//") -> "https:$rawHref"
                rawHref.startsWith("/") -> "https://duckduckgo.com$rawHref"
                else -> rawHref
            }
            val uddgIdx = normalized.indexOf("uddg=")
            if (uddgIdx == -1) return normalized
            val after = normalized.substring(uddgIdx + 5)
            val encodedTarget = after.substringBefore('&')
            return runCatching { URLDecoder.decode(encodedTarget, "UTF-8") }
                .getOrDefault(normalized)
        }

        internal fun extractReadableText(html: String, maxChars: Int): String {
            val title = TITLE_TAG_REGEX.find(html)
                ?.groupValues
                ?.getOrNull(1)
                ?.let(::cleanHtmlText)
                .orEmpty()
            val withoutComments = HTML_COMMENT_REGEX.replace(html, " ")
            val withoutBlocks = REMOVE_BLOCK_REGEX.replace(withoutComments, " ")
            val plain = cleanHtmlText(withoutBlocks)
            val combined = if (title.isNotBlank() && !plain.startsWith(title, ignoreCase = true)) {
                "$title — $plain"
            } else {
                plain
            }
            return if (combined.length > maxChars) {
                combined.take(maxChars).trimEnd() + "…"
            } else {
                combined
            }
        }

        internal fun cleanHtmlText(raw: String): String {
            val stripped = HTML_TAG_REGEX.replace(raw, " ")
            val decoded = decodeHtmlEntities(stripped)
            return WHITESPACE_REGEX.replace(decoded, " ").trim()
        }

        internal fun decodeHtmlEntities(input: String): String {
            var s = input
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
            val matcher = NUMERIC_ENTITY_REGEX.matcher(s)
            val sb = StringBuffer()
            while (matcher.find()) {
                val token = matcher.group(1).orEmpty()
                val codePoint = if (token.startsWith("x", ignoreCase = true)) {
                    token.substring(1).toIntOrNull(16)
                } else {
                    token.toIntOrNull(10)
                }
                val replacement = if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                    String(Character.toChars(codePoint))
                } else {
                    matcher.group(0).orEmpty()
                }
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement))
            }
            matcher.appendTail(sb)
            return sb.toString()
        }

        internal fun validatePublicHttpUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return "URL is empty."
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return "Invalid URL."
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return "Only http/https URLs are allowed."
            val host = uri.host?.lowercase()?.trim().orEmpty()
            if (host.isEmpty()) return "URL is missing a host."
            if (host == "localhost" || host == "0.0.0.0" || host.endsWith(".local") || host.endsWith(".internal")) {
                return "Local/private URLs are blocked."
            }
            if (isPrivateOrLoopbackHost(host)) {
                return "Private/internal IP addresses are blocked."
            }
            return null
        }

        private fun isPrivateOrLoopbackHost(host: String): Boolean {
            if (host == "::1" || host == "[::1]") return true
            val literalIpv4 = host.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$"""))
            if (literalIpv4) {
                val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return true
                return addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress
            }
            return false
        }

        fun formatResultsForAgent(query: String, results: List<WebSearchResult>): String {
            if (results.isEmpty()) return "No web results found for \"$query\"."
            return buildString {
                append("Web results for \"$query\": ")
                results.forEachIndexed { idx, r ->
                    if (idx > 0) append(" | ")
                    append("${idx + 1}. ${r.title}")
                    if (r.snippet.isNotBlank()) append(" — ${r.snippet.take(180)}")
                    append(" (${r.url})")
                }
            }
        }
    }
}
