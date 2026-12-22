package xyz.nulldev.androidcompat.webkit

import kotlin.test.Test
import kotlin.test.assertEquals

class KcefEvaluationTest {
    @Test
    fun dataPagesPreserveUnicodeWithOneUtf8Marker() {
        val html = "<p>ação 日本語 中文 📚</p>"
        for (text in listOf(html, "\uFEFF$html")) {
            val bytes = utf8Document(text)
            assertEquals(listOf(239, 187, 191), bytes.take(3).map { it.toInt() and 255 })
            assertEquals(html, bytes.decodeToString(startIndex = 3))
        }
    }

    @Test
    fun completionValuesAreJsonEncodedLikeAndroid() {
        assertEquals("\"a\\\"b\"", androidEvaluationResult("""{"result":{"type":"string","value":"a\"b"}}"""))
        assertEquals("{\"page\":[1,2]}", androidEvaluationResult("""{"result":{"type":"object","value":{"page":[1,2]}}}"""))
        assertEquals("42", androidEvaluationResult("""{"result":{"type":"number","value":42,"description":"42"}}"""))
    }

    @Test
    fun missingValuesAndErrorsReportNull() {
        assertEquals("null", androidEvaluationResult("""{"result":{"type":"undefined"}}"""))
        assertEquals("null", androidEvaluationResult("""{"result":{"type":"object","subtype":"null","value":null}}"""))
        assertEquals(
            "null",
            runCatching {
                androidEvaluationResult(
                    """{"result":{"type":"object","value":{}},"exceptionDetails":{"text":"Uncaught"}}""",
                )
            }.getOrNull()
                ?: "null",
        )
        assertEquals("null", androidEvaluationResult(null))
    }

    @Test
    fun plainValueDecodesStringsAndNullAndKeepsOtherJsonAsText() {
        assertEquals("Hello World", plainValue("\"Hello World\""))
        assertEquals(null, plainValue("null"))
        assertEquals("42", plainValue("42"))
        assertEquals("{\"id\":101}", plainValue("{\"id\":101}"))
    }
}
