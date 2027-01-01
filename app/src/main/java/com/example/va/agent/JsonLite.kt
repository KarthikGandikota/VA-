package com.example.va.agent

/**
 * Small JSON reader/writer that works on the JVM unit-test classpath.
 * Android's org.json is stubbed in local unit tests, so the agent parser
 * cannot depend on it.
 */
sealed class JsonValue {
    data class Obj(val fields: LinkedHashMap<String, JsonValue>) : JsonValue()
    data class Arr(val items: List<JsonValue>) : JsonValue()
    data class Str(val value: String) : JsonValue()
    data class Num(val value: Double) : JsonValue()
    data class Bool(val value: Boolean) : JsonValue()
    data object Null : JsonValue()

    fun asObject(): Obj? = this as? Obj
    fun asArray(): Arr? = this as? Arr
    fun asString(): String? = when (this) {
        is Str -> value
        is Num -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
        is Bool -> value.toString()
        else -> null
    }
    fun asBoolean(): Boolean? = (this as? Bool)?.value
    fun asDouble(): Double? = when (this) {
        is Num -> value
        is Str -> value.toDoubleOrNull()
        else -> null
    }
    fun asInt(): Int? = asDouble()?.toInt()
}

object JsonLite {

    fun parse(text: String): JsonValue {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.exhausted) {
            throw JsonLiteException("Unexpected trailing JSON content.")
        }
        return value
    }

    fun parseOrNull(text: String): JsonValue? = runCatching { parse(text) }.getOrNull()

    fun extractObject(text: String): JsonValue.Obj? {
        val fenced = FENCE.find(text)?.groupValues?.getOrNull(1)
        val candidates = listOfNotNull(fenced, text)
        for (candidate in candidates) {
            val start = candidate.indexOf('{')
            if (start < 0) continue
            val slice = sliceBalanced(candidate, start) ?: continue
            val parsed = parseOrNull(slice)?.asObject()
            if (parsed != null) return parsed
        }
        return null
    }

    fun stringify(value: JsonValue): String = buildString { write(value, this) }

    fun obj(vararg pairs: Pair<String, JsonValue>): JsonValue.Obj {
        return JsonValue.Obj(linkedMapOf(*pairs))
    }

    fun str(value: String) = JsonValue.Str(value)
    fun num(value: Number) = JsonValue.Num(value.toDouble())
    fun bool(value: Boolean) = JsonValue.Bool(value)

    fun fromAny(value: Any?): JsonValue = when (value) {
        null -> JsonValue.Null
        is JsonValue -> value
        is String -> JsonValue.Str(value)
        is Boolean -> JsonValue.Bool(value)
        is Number -> JsonValue.Num(value.toDouble())
        is Map<*, *> -> JsonValue.Obj(
            LinkedHashMap<String, JsonValue>().apply {
                value.forEach { (key, item) ->
                    if (key != null) put(key.toString(), fromAny(item))
                }
            },
        )
        is Iterable<*> -> JsonValue.Arr(value.map { fromAny(it) })
        else -> JsonValue.Str(value.toString())
    }

    fun toAny(value: JsonValue): Any? = when (value) {
        is JsonValue.Obj -> value.fields.mapValues { toAny(it.value) }
        is JsonValue.Arr -> value.items.map { toAny(it) }
        is JsonValue.Str -> value.value
        is JsonValue.Num -> if (value.value % 1.0 == 0.0) value.value.toLong() else value.value
        is JsonValue.Bool -> value.value
        JsonValue.Null -> null
    }

    fun stringMap(obj: JsonValue.Obj): Map<String, Any?> {
        return obj.fields.mapValues { toAny(it.value) }
    }

    private fun write(value: JsonValue, out: StringBuilder) {
        when (value) {
            is JsonValue.Obj -> {
                out.append('{')
                value.fields.entries.forEachIndexed { index, entry ->
                    if (index > 0) out.append(',')
                    writeString(entry.key, out)
                    out.append(':')
                    write(entry.value, out)
                }
                out.append('}')
            }
            is JsonValue.Arr -> {
                out.append('[')
                value.items.forEachIndexed { index, item ->
                    if (index > 0) out.append(',')
                    write(item, out)
                }
                out.append(']')
            }
            is JsonValue.Str -> writeString(value.value, out)
            is JsonValue.Num -> {
                val number = value.value
                if (number % 1.0 == 0.0 && number in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) {
                    out.append(number.toLong())
                } else {
                    out.append(number)
                }
            }
            is JsonValue.Bool -> out.append(value.value)
            JsonValue.Null -> out.append("null")
        }
    }

    private fun writeString(value: String, out: StringBuilder) {
        out.append('"')
        value.forEach { char ->
            when (char) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (char.code < 0x20) {
                    out.append("\\u%04x".format(char.code))
                } else {
                    out.append(char)
                }
            }
        }
        out.append('"')
    }

    private fun sliceBalanced(text: String, start: Int): String? {
        var depth = 0
        var inString = false
        var escape = false
        for (index in start until text.length) {
            val char = text[index]
            if (inString) {
                when {
                    escape -> escape = false
                    char == '\\' -> escape = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, index + 1)
                }
            }
        }
        return null
    }

    private val FENCE = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)

    private class Parser(private val text: String) {
        var index = 0
        val exhausted: Boolean get() = index >= text.length

        fun parseValue(): JsonValue {
            skipWhitespace()
            if (exhausted) throw JsonLiteException("Unexpected end of JSON.")
            return when (val char = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonValue.Str(parseString())
                't' -> parseLiteral("true", JsonValue.Bool(true))
                'f' -> parseLiteral("false", JsonValue.Bool(false))
                'n' -> parseLiteral("null", JsonValue.Null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw JsonLiteException("Unexpected character '$char' at $index.")
            }
        }

        fun skipWhitespace() {
            while (!exhausted && text[index].isWhitespace()) index++
        }

        private fun parseObject(): JsonValue.Obj {
            expect('{')
            val fields = LinkedHashMap<String, JsonValue>()
            skipWhitespace()
            if (peek('}')) {
                index++
                return JsonValue.Obj(fields)
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                fields[key] = parseValue()
                skipWhitespace()
                when {
                    peek(',') -> index++
                    peek('}') -> {
                        index++
                        return JsonValue.Obj(fields)
                    }
                    else -> throw JsonLiteException("Expected ',' or '}' at $index.")
                }
            }
        }

        private fun parseArray(): JsonValue.Arr {
            expect('[')
            val items = mutableListOf<JsonValue>()
            skipWhitespace()
            if (peek(']')) {
                index++
                return JsonValue.Arr(items)
            }
            while (true) {
                items += parseValue()
                skipWhitespace()
                when {
                    peek(',') -> index++
                    peek(']') -> {
                        index++
                        return JsonValue.Arr(items)
                    }
                    else -> throw JsonLiteException("Expected ',' or ']' at $index.")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val out = StringBuilder()
            while (!exhausted) {
                val char = text[index++]
                when (char) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (exhausted) throw JsonLiteException("Unterminated escape.")
                        when (val escaped = text[index++]) {
                            '"', '\\', '/' -> out.append(escaped)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) throw JsonLiteException("Bad unicode escape.")
                                val hex = text.substring(index, index + 4)
                                out.append(hex.toInt(16).toChar())
                                index += 4
                            }
                            else -> throw JsonLiteException("Bad escape '\\$escaped'.")
                        }
                    }
                    else -> out.append(char)
                }
            }
            throw JsonLiteException("Unterminated string.")
        }

        private fun parseNumber(): JsonValue.Num {
            val start = index
            if (peek('-')) index++
            while (!exhausted && text[index].isDigit()) index++
            if (peek('.')) {
                index++
                while (!exhausted && text[index].isDigit()) index++
            }
            if (peek('e') || peek('E')) {
                index++
                if (peek('+') || peek('-')) index++
                while (!exhausted && text[index].isDigit()) index++
            }
            val raw = text.substring(start, index)
            val number = raw.toDoubleOrNull() ?: throw JsonLiteException("Invalid number '$raw'.")
            return JsonValue.Num(number)
        }

        private fun parseLiteral(literal: String, value: JsonValue): JsonValue {
            if (!text.startsWith(literal, index)) {
                throw JsonLiteException("Expected $literal at $index.")
            }
            index += literal.length
            return value
        }

        private fun expect(char: Char) {
            skipWhitespace()
            if (exhausted || text[index] != char) {
                throw JsonLiteException("Expected '$char' at $index.")
            }
            index++
        }

        private fun peek(char: Char): Boolean = !exhausted && text[index] == char
    }
}

class JsonLiteException(message: String) : IllegalArgumentException(message)
