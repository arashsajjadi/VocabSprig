package com.arashsajjadi.vocabsprig.data.sources

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A problem inside one record; the reader adds the file and line. */
class FieldProblem(val error: PackError, message: String) : Exception(message)

/**
 * Reads one JSON object field by field, so every type and length is explicit and unknown fields are refused.
 * Text is shown to the learner and read aloud, so markup, control and direction-override characters are too.
 */
class Fields(private val json: JsonObject, private val path: String = "") {
    private val read = HashSet<String>()

    fun has(name: String): Boolean = name in json

    fun text(name: String, max: Int, min: Int = 1, multiline: Boolean = false): String =
        optText(name, max, min, multiline) ?: fail(name, "is missing")

    fun optText(name: String, max: Int, min: Int = 1, multiline: Boolean = false): String? {
        val element = element(name) ?: return null
        val primitive = element as? JsonPrimitive
        if (primitive == null || !primitive.isString) fail(name, "must be text")
        return checkText(name, primitive.content, max, min, multiline)
    }

    fun oneOf(name: String, allowed: Set<String>): String {
        val value = text(name, 80)
        if (value !in allowed) fail(name, "is not one of the allowed values")
        return value
    }

    fun int(name: String, range: IntRange): Int = optInt(name, range) ?: fail(name, "is missing")

    fun optInt(name: String, range: IntRange): Int? {
        val element = element(name) ?: return null
        val primitive = element as? JsonPrimitive
        val value = primitive?.takeIf { !it.isString }?.content?.toLongOrNull() ?: fail(name, "must be a whole number")
        if (value !in range.first.toLong()..range.last.toLong()) fail(name, "is out of range")
        return value.toInt()
    }

    fun long(name: String, range: LongRange): Long {
        val primitive = element(name) as? JsonPrimitive
        val value = primitive?.takeIf { !it.isString }?.content?.toLongOrNull() ?: fail(name, "must be a whole number")
        if (value !in range) fail(name, "is out of range")
        return value
    }

    fun bool(name: String, default: Boolean = false): Boolean {
        val element = element(name) ?: return default
        val primitive = element as? JsonPrimitive
        return when (primitive?.takeIf { !it.isString }?.content) {
            "true" -> true
            "false" -> false
            else -> fail(name, "must be true or false")
        }
    }

    fun strings(name: String, maxItems: Int, maxChars: Int, required: Boolean = false, multiline: Boolean = false): List<String> {
        val items = array(name, maxItems, required) ?: return emptyList()
        return items.mapIndexed { index, item ->
            val primitive = item as? JsonPrimitive
            if (primitive == null || !primitive.isString) fail("$name[$index]", "must be text")
            checkText("$name[$index]", primitive.content, maxChars, 1, multiline)
        }
    }

    fun number(name: String): Double {
        val primitive = element(name) as? JsonPrimitive
        return primitive?.takeIf { !it.isString }?.content?.toDoubleOrNull() ?: fail(name, "must be a number")
    }

    /** A list of lists of text, such as the accepted orders of a sentence. */
    fun stringLists(name: String, maxItems: Int, maxInner: Int, maxChars: Int): List<List<String>> {
        val items = array(name, maxItems, false) ?: return emptyList()
        return items.mapIndexed { index, item ->
            val inner = item as? JsonArray ?: fail("$name[$index]", "must be a list")
            if (inner.size > maxInner) fail("$name[$index]", "has too many items")
            inner.map { value ->
                val primitive = value as? JsonPrimitive
                if (primitive == null || !primitive.isString) fail("$name[$index]", "must hold text")
                checkText("$name[$index]", primitive.content, maxChars, 1, false)
            }
        }
    }

    fun objects(name: String, maxItems: Int, required: Boolean = false): List<Fields> {
        val items = array(name, maxItems, required) ?: return emptyList()
        return items.mapIndexed { index, item ->
            Fields(item as? JsonObject ?: fail("$name[$index]", "must be an object"), "$path$name[$index].")
        }
    }

    fun obj(name: String): Fields =
        Fields(element(name) as? JsonObject ?: fail(name, "must be an object"), "$path$name.")

    /** Throws for any field that nothing above asked for. */
    fun done() {
        val unknown = json.keys.firstOrNull { it !in read }
        if (unknown != null) fail(unknown.take(60), "is not a known field")
    }

    fun fail(name: String, message: String, error: PackError = PackError.INVALID_FIELD): Nothing =
        throw FieldProblem(error, "$path$name $message")

    private fun element(name: String): JsonElement? {
        read += name
        return json[name]?.takeIf { it != JsonNull }
    }

    private fun array(name: String, maxItems: Int, required: Boolean): JsonArray? {
        val element = element(name) ?: if (required) fail(name, "is missing") else return null
        val items = element as? JsonArray ?: fail(name, "must be a list")
        if (required && items.isEmpty()) fail(name, "must not be empty")
        if (items.size > maxItems) fail(name, "has too many items")
        return items
    }

    private fun checkText(name: String, value: String, max: Int, min: Int, multiline: Boolean): String {
        if (value.length > max) fail(name, "is longer than $max characters")
        if (value.trim().length < min) fail(name, if (min == 1) "is empty" else "is too short")
        for (c in value) {
            if (Character.isISOControl(c) && !(multiline && c == '\n')) fail(name, "has a control character", PackError.UNSAFE_TEXT)
            if (c in DIRECTION_OVERRIDES) fail(name, "has a text direction override", PackError.UNSAFE_TEXT)
        }
        if (MARKUP.containsMatchIn(value)) fail(name, "contains markup", PackError.UNSAFE_TEXT)
        return value
    }

    private companion object {
        val MARKUP = Regex("</?[A-Za-z][^<>]{0,200}>|<!--|<!DOCTYPE|javascript:", RegexOption.IGNORE_CASE)
        val DIRECTION_OVERRIDES = setOf('\u202A', '\u202B', '\u202C', '\u202D', '\u202E', '\u2066', '\u2067', '\u2068', '\u2069')
    }
}
