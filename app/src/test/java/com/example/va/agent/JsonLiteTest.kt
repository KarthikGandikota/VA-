package com.example.va.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonLiteTest {
    @Test
    fun parsesObjectAndExtractsFromFence() {
        val raw = """
            Here is the plan:
            ```json
            {"task":"Open Settings","steps":[{"id":1,"tool":"open_application","args":{"app_name":"Settings"}}]}
            ```
        """.trimIndent()
        val obj = JsonLite.extractObject(raw)
        assertNotNull(obj)
        assertEquals("Open Settings", obj!!.fields["task"]?.asString())
        val steps = obj.fields["steps"]?.asArray()
        assertEquals(1, steps?.items?.size)
    }

    @Test
    fun roundTripKeepsNestedValues() {
        val original = JsonLite.obj(
            "ok" to JsonLite.bool(true),
            "count" to JsonLite.num(3),
            "name" to JsonLite.str("VA"),
        )
        val parsed = JsonLite.parse(JsonLite.stringify(original)).asObject()
        assertEquals(true, parsed?.fields?.get("ok")?.asBoolean())
        assertEquals(3, parsed?.fields?.get("count")?.asInt())
        assertEquals("VA", parsed?.fields?.get("name")?.asString())
    }

    @Test
    fun rejectsTrailingJunkWhenParsingStrictly() {
        val failed = runCatching { JsonLite.parse("{\"a\":1} leftover") }.isFailure
        assertTrue(failed)
    }
}
