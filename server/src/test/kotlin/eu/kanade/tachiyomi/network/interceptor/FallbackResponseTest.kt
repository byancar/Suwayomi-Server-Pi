package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class FallbackResponseTest {
    private fun fallback(
        text: String?,
        accept: String = "*/*",
        path: String = "api/v1/items",
        headers: Map<String, String>? = null,
    ): Response? {
        val request =
            Request
                .Builder()
                .url("https://example.org/$path")
                .header("Accept", accept)
                .build()
        val original =
            Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_2)
                .code(403)
                .message("Forbidden")
                .header("Content-Encoding", "gzip")
                .header("Content-Length", "1024")
                .header("Set-Cookie", "obsolete")
                .build()
        return fallbackResponse(original, 200, text, headers)
    }

    @Test
    fun unwrapsViewerAndReplacesErrorHeaders() {
        val html =
            """<html><head><meta name="color-scheme"></head><body>""" +
                """<pre>{"x":"a  &amp; b"}</pre><div class="json-formatter-container"></div></body></html>"""
        fallback(html)!!.use {
            assertEquals(200, it.code)
            assertEquals("application/json; charset=utf-8", it.header("Content-Type"))
            assertNull(it.header("Content-Encoding"))
            assertNull(it.header("Content-Length"))
            assertNull(it.header("Set-Cookie"))
            assertEquals("""{"x":"a  & b"}""", it.body.string())
        }
    }

    @Test
    fun rejectsInvalidApiBodies() {
        for (value in listOf(null, "", " ", "{bad}", "<html>Denied</html>", "<pre>Forbidden</pre>", "<div>Blocked</div><pre>[]</pre>")) {
            assertFailsWith<IOException> { fallback(value) }
        }
        assertFailsWith<IOException> { fallback("oops", "application/problem+json", "search") }
        assertFailsWith<IOException> { fallback("oops", path = "search", headers = mapOf("content-type" to "application/json")) }
    }

    @Test
    fun preservesJsonAndHtml() {
        assertEquals("[1]", fallback("[1]")!!.body.string())
        val page = "<pre>[]</pre>"
        assertEquals(page, fallback(page, "text/html")!!.body.string())
        assertEquals("<article>Title</article>", fallback("<article>Title</article>", path = "series")!!.body.string())
    }

    @Test
    fun skipsImagePreview() {
        assertNull(fallback("<title>cover.png (32\u00d732)</title>"))
    }

    @Test
    fun reportsSourceErrorsWithoutLeakingQueryOrRepeatingRequests() {
        val request = Request.Builder().url("https://example.org/api?key=secret").build()
        val original =
            Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_2)
                .code(403)
                .message("Forbidden")
                .build()
        checkDocumentStatus(original, 200, null)
        for (code in listOf(401, 403, 429, 500, 503, 0)) {
            val failure =
                assertFailsWith<IOException> {
                    checkDocumentStatus(original, code, mapOf("retry-after" to "30"))
                }
            val message = failure.message.orEmpty()
            assertEquals(false, message.contains("secret"))
            assertEquals(true, message.contains("HTTP ${if (code == 0) 403 else code}"))
            if (code == 429) assertEquals(true, message.contains("30 seconds"))
            if (code == 0) assertEquals(true, message.contains("status unavailable"))
        }
    }
}
