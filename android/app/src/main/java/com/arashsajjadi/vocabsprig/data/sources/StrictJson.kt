package com.arashsajjadi.vocabsprig.data.sources

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * RFC 8259 JSON with the two checks untrusted files need: a repeated object key is refused (other parsers
 * silently keep the last one) and nesting is bounded.
 */
object StrictJson {
    class Problem(val duplicateKey: Boolean, message: String) : Exception(message)

    const val MAX_DEPTH = 32

    fun parse(text: String): JsonElement {
        val parser = Parser(text)
        val value = parser.value(0)
        parser.skipSpace()
        if (!parser.atEnd()) parser.fail("unexpected text after the value")
        return value
    }

    private class Parser(private val s: String) {
        private var i = 0

        fun atEnd() = i >= s.length

        fun fail(message: String): Nothing = throw Problem(false, "$message at character ${i + 1}")

        fun skipSpace() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\t' || s[i] == '\n' || s[i] == '\r')) i++
        }

        fun value(depth: Int): JsonElement {
            if (depth > MAX_DEPTH) fail("too deeply nested")
            skipSpace()
            if (atEnd()) fail("unexpected end")
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> array(depth)
                '"' -> JsonPrimitive(string())
                't' -> literal("true", JsonPrimitive(true))
                'f' -> literal("false", JsonPrimitive(false))
                'n' -> literal("null", JsonNull)
                else -> if (c == '-' || c in '0'..'9') number() else fail("unexpected '$c'")
            }
        }

        private fun literal(word: String, result: JsonElement): JsonElement {
            if (!s.startsWith(word, i)) fail("expected $word")
            i += word.length
            return result
        }

        private fun obj(depth: Int): JsonObject {
            i++
            val fields = LinkedHashMap<String, JsonElement>()
            skipSpace()
            if (!atEnd() && s[i] == '}') {
                i++
                return JsonObject(fields)
            }
            while (true) {
                skipSpace()
                if (atEnd() || s[i] != '"') fail("expected a field name")
                val name = string()
                if (name in fields) throw Problem(true, "field \"${name.take(40)}\" appears twice")
                skipSpace()
                if (atEnd() || s[i] != ':') fail("expected ':'")
                i++
                fields[name] = value(depth + 1)
                skipSpace()
                if (atEnd()) fail("unclosed object")
                if (s[i] == ',') {
                    i++
                    continue
                }
                if (s[i] != '}') fail("expected ',' or '}'")
                i++
                return JsonObject(fields)
            }
        }

        private fun array(depth: Int): JsonArray {
            i++
            val items = mutableListOf<JsonElement>()
            skipSpace()
            if (!atEnd() && s[i] == ']') {
                i++
                return JsonArray(items)
            }
            while (true) {
                items += value(depth + 1)
                skipSpace()
                if (atEnd()) fail("unclosed array")
                if (s[i] == ',') {
                    i++
                    continue
                }
                if (s[i] != ']') fail("expected ',' or ']'")
                i++
                return JsonArray(items)
            }
        }

        private fun string(): String {
            i++
            val out = StringBuilder()
            while (true) {
                if (atEnd()) fail("unclosed string")
                val c = s[i]
                if (c == '"') {
                    i++
                    break
                }
                if (c < ' ') fail("control character in a string")
                if (c != '\\') {
                    out.append(c)
                    i++
                    continue
                }
                if (i + 1 >= s.length) fail("unclosed escape")
                when (s[i + 1]) {
                    '"' -> out.append('"')
                    '\\' -> out.append('\\')
                    '/' -> out.append('/')
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000c')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    'u' -> {
                        if (i + 6 > s.length) fail("short unicode escape")
                        val code = s.substring(i + 2, i + 6).toIntOrNull(16) ?: fail("bad unicode escape")
                        out.append(code.toChar())
                        i += 4
                    }
                    else -> fail("unknown escape")
                }
                i += 2
            }
            var k = 0
            while (k < out.length) {
                val c = out[k]
                if (c.isHighSurrogate() && k + 1 < out.length && out[k + 1].isLowSurrogate()) {
                    k += 2
                    continue
                }
                if (c.isSurrogate()) fail("unpaired surrogate")
                k++
            }
            return out.toString()
        }

        private fun number(): JsonPrimitive {
            val start = i
            if (s[i] == '-') i++
            if (atEnd() || s[i] !in '0'..'9') fail("bad number")
            if (s[i] == '0') i++ else digits()
            var integral = true
            if (!atEnd() && s[i] == '.') {
                integral = false
                i++
                if (atEnd() || s[i] !in '0'..'9') fail("bad fraction")
                digits()
            }
            if (!atEnd() && (s[i] == 'e' || s[i] == 'E')) {
                integral = false
                i++
                if (!atEnd() && (s[i] == '+' || s[i] == '-')) i++
                if (atEnd() || s[i] !in '0'..'9') fail("bad exponent")
                digits()
            }
            val text = s.substring(start, i)
            if (integral) text.toLongOrNull()?.let { return JsonPrimitive(it) }
            val value = text.toDouble()
            if (!value.isFinite()) fail("number out of range")
            return JsonPrimitive(value)
        }

        private fun digits() {
            while (!atEnd() && s[i] in '0'..'9') i++
        }
    }
}
