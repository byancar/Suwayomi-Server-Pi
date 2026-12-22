package eu.kanade.tachiyomi.network.interceptor

import io.github.oshai.kotlinlogging.KotlinLogging
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.Jsoup
import tools.jackson.core.JacksonException
import tools.jackson.core.json.JsonFactory
import java.io.IOException

private val CHROME_IMAGE_TEMPLATE_REGEX = Regex("""<title>(.*?) \(\d+×\d+\)</title>""")
private val jsonFactory = JsonFactory()
private val fallbackLogger = KotlinLogging.logger("CloudflareInterceptor")

private fun String.isJsonType() = this == "application/json" || endsWith("+json")

// A Chromium viewer can wrap plain JSON in a single pre element.
private fun String.viewerText(): String? {
    val document = Jsoup.parse(this)
    document.select("body > div.json-formatter-container:empty").remove()
    val pre = document.body().children().singleOrNull() ?: return null
    if (pre.tagName() != "pre" || pre.childrenSize() != 0) return null
    if (document.body().ownText().isNotBlank() || document.selectFirst("script, title") != null) return null
    return pre.wholeText().trim()
}

internal fun fallbackResponse(
    original: Response,
    status: Int,
    content: String?,
    headers: Map<String, String>?,
): Response? {
    val request = original.request
    val raw =
        content
            .orEmpty()
            .trimStart()
            .removePrefix("\uFEFF")
            .trimStart()
    val html = raw.startsWith("<")
    if (html && CHROME_IMAGE_TEMPLATE_REGEX.containsMatchIn(raw)) return null

    val accept =
        request
            .header("Accept")
            .orEmpty()
            .lowercase()
            .split(',')
            .map { it.substringBefore(';').trim() }
    val declared =
        headers
            ?.entries
            ?.firstOrNull { it.key.equals("Content-Type", true) }
            ?.value
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
    val wantsHtml = "text/html" in accept || "application/xhtml+xml" in accept
    val url = request.url
    val unspecified = accept.all { it.isEmpty() || it == "*/*" }
    val expectsJson =
        !wantsHtml && (
            accept.any { it.isJsonType() } || declared?.isJsonType() == true ||
                (unspecified && ("api" in url.pathSegments || url.encodedPath.endsWith(".json")))
        )
    val candidate = if (html && !wantsHtml) raw.viewerText() else raw
    val json =
        if (candidate != null && (expectsJson || candidate.startsWith("{") || candidate.startsWith("["))) {
            try {
                jsonFactory.createParser(candidate).use { parser ->
                    if (parser.nextToken() == null) return@use null
                    parser.skipChildren()
                    candidate.takeIf { parser.nextToken() == null }
                }
            } catch (_: JacksonException) {
                null
            }
        } else {
            null
        }

    if (raw.isBlank() || (expectsJson && json == null)) {
        val received =
            if (raw.isBlank()) {
                "empty"
            } else if (html) {
                "html"
            } else {
                "invalid"
            }
        fallbackLogger.warn {
            "Invalid fallback host=${url.host} originalStatus=${original.code} expected=${if (expectsJson) "json" else "content"} received=$received"
        }
        throw IOException("Invalid response from ${url.host} (original HTTP ${original.code}, fallback $received)")
    }

    val type =
        if (json != null) {
            "application/json"
        } else if (html) {
            "text/html"
        } else {
            "text/plain"
        }
    return Response
        .Builder()
        .request(request)
        .protocol(original.protocol)
        .code(status)
        .message("FlareSolverr")
        .header("Content-Type", "$type; charset=utf-8")
        .body((json ?: content.orEmpty()).toResponseBody("$type; charset=utf-8".toMediaType()))
        .build()
}

// A successful POST /v1 can still describe an HTTP error from the source.
internal fun checkDocumentStatus(
    original: Response,
    status: Int,
    headers: Map<String, String>?,
) {
    if (status in 200..299) return
    val host = original.request.url.host
    val reason =
        when (status) {
            401 -> {
                "Authentication required"
            }

            403 -> {
                "Access denied by source"
            }

            429 -> {
                val delay =
                    headers?.entries?.firstOrNull { it.key.equals("Retry-After", true) }?.value
                        ?: original.header("Retry-After")
                val seconds = delay?.toLongOrNull()?.takeIf { it >= 0 }
                if (seconds == null) "Rate limited" else "Rate limited, retry after $seconds seconds"
            }

            in 500..599 -> {
                "Source unavailable"
            }

            in 300..499 -> {
                "Source request failed"
            }

            else -> {
                "Document status unavailable"
            }
        }
    val code = if (status in 300..599) status else original.code
    throw IOException("$reason for $host (HTTP $code)")
}
