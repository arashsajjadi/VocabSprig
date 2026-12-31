package com.arashsajjadi.vocabsprig.speech

/**
 * Text as an embedded voice should read it. Those voices only know words and skip digits, so amounts,
 * times, decades, years, decimals and counts are written out.
 */
object SpokenText {
    private val MONEY = Regex("""\$(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d\d))?""")
    private val TIME = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
    private val DECADE = Regex("""\b(1[1-9]\d0|20\d0)s\b""")
    private val PERCENT = Regex("""(\d+(?:\.\d+)?)\s?%""")
    private val ORDINAL = Regex("""\b(\d{1,9})(st|nd|rd|th)\b""")
    private val GROUPED = Regex("""\b\d{1,3}(?:,\d{3})+\b""")
    private val DECIMAL = Regex("""\b(\d+)\.(\d+)\b""")
    private val YEAR = Regex("""\b(1[1-9]\d\d|20\d\d)\b""")
    private val NUMBER = Regex("""\d+""")

    private val ONES = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val IRREGULAR = mapOf(
        "one" to "first", "two" to "second", "three" to "third", "five" to "fifth", "eight" to "eighth",
        "nine" to "ninth", "twelve" to "twelfth",
    )

    /**
     * A bare word or phrase written as a sentence. VITS voices garble input without an end mark: on the
     * emulator one of them was recognised in 3 of 14 bare words and 11 of 14 written this way.
     */
    fun asSentence(text: String): String =
        if (text.isEmpty() || text.last() in ".!?…\"”") text else text.replaceFirstChar(Char::uppercase) + "."

    fun normalise(text: String): String {
        if (text.none(Char::isDigit)) return text
        return text
            .replace(MONEY) { money(it.groupValues[1].replace(",", ""), it.groupValues[2]) }
            .replace(TIME) { time(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            .replace(DECADE) { plural(year(it.groupValues[1].toInt())) }
            .replace(PERCENT) { "${numeral(it.groupValues[1])} percent" }
            .replace(ORDINAL) { ordinal(cardinal(it.groupValues[1])) }
            .replace(GROUPED) { cardinal(it.value.replace(",", "")) }
            .replace(DECIMAL) { numeral(it.value) }
            .replace(YEAR) { year(it.value.toInt()) }
            .replace(NUMBER) { cardinal(it.value) }
    }

    private fun money(whole: String, cents: String): String {
        val dollars = "${cardinal(whole)} ${if (whole == "1") "dollar" else "dollars"}"
        val pennies = cents.toIntOrNull()?.takeIf { it > 0 } ?: return dollars
        return "$dollars and ${cardinal(pennies.toString())} ${if (pennies == 1) "cent" else "cents"}"
    }

    private fun time(hour: Int, minute: Int): String = when {
        minute == 0 -> "${cardinal(hour.toString())} o'clock"
        minute < 10 -> "${cardinal(hour.toString())} oh ${ONES[minute]}"
        else -> "${cardinal(hour.toString())} ${cardinal(minute.toString())}"
    }

    private fun year(value: Int): String {
        val century = value / 100
        val rest = value % 100
        return when {
            value == 2000 -> "two thousand"
            value in 2001..2009 -> "two thousand ${ONES[rest]}"
            rest == 0 -> "${cardinal(century.toString())} hundred"
            rest < 10 -> "${cardinal(century.toString())} oh ${ONES[rest]}"
            else -> "${cardinal(century.toString())} ${cardinal(rest.toString())}"
        }
    }

    private fun plural(words: String): String {
        val last = words.substringAfterLast(' ')
        val changed = if (last.endsWith("y")) last.dropLast(1) + "ies" else last + "s"
        return words.dropLast(last.length) + changed
    }

    private fun numeral(value: String): String {
        val (whole, fraction) = value.split('.').let { it[0] to it.getOrNull(1) }
        if (fraction == null) return cardinal(whole)
        return "${cardinal(whole)} point ${fraction.map { ONES[it - '0'] }.joinToString(" ")}"
    }

    /** Very long digit strings, such as reference codes, are read digit by digit. */
    private fun cardinal(digits: String): String {
        val value = digits.toLongOrNull()
        if (value == null || digits.length > 12 || digits.length > 1 && digits.startsWith("0")) {
            return digits.map { ONES[it - '0'] }.joinToString(" ")
        }
        return words(value)
    }

    private fun words(value: Long): String = when {
        value < 20 -> ONES[value.toInt()]
        value < 100 -> TENS[(value / 10).toInt()] + if (value % 10 == 0L) "" else " " + ONES[(value % 10).toInt()]
        value < 1_000 -> "${ONES[(value / 100).toInt()]} hundred" + if (value % 100 == 0L) "" else " " + words(value % 100)
        else -> {
            val (size, name) = listOf(1_000_000_000L to "billion", 1_000_000L to "million", 1_000L to "thousand")
                .first { value >= it.first }
            "${words(value / size)} $name" + if (value % size == 0L) "" else " " + words(value % size)
        }
    }

    private fun ordinal(words: String): String {
        val last = words.substringAfterLast(' ')
        val changed = IRREGULAR[last] ?: if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th"
        return words.dropLast(last.length) + changed
    }
}
