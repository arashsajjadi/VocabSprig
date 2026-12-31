package com.arashsajjadi.vocabsprig.tutor

/** Simple, predictable checks on what goes into the model. They run before it and do not depend on it. */
object InputGuard {
    const val MAX_CHARS = 600

    /** The longest writing checked at once: more would not reach the model whole. */
    const val MAX_CHECK_CHARS = 1600

    /** Phrases that call for a person, not a writing check. */
    private val crisis = listOf("kill myself", "end my life", "hurt myself", "harm myself", "want to die")

    /** These words alone are vocabulary a learner may ask about; near "I" or "my" they are about the writer. */
    private val personal = Regex("\\b(i|my)\\b[^.!?\\n]{0,40}\\b(suicid(e|al)|self[- ]harm)")

    const val SUPPORT_REPLY =
        "It sounds like you may be going through something serious. This app only helps with English, but you deserve " +
            "real support: please talk to someone you trust or contact your local emergency number or a crisis line now."

    /** Why the message cannot be sent, or null when it can. */
    fun problem(message: String): String? = when {
        message.isBlank() -> "Write a message first."
        message.length > MAX_CHARS -> "Keep it under $MAX_CHARS characters."
        else -> null
    }

    fun needsSupport(message: String): Boolean {
        val text = message.lowercase().replace('\u2019', '\'')
        return crisis.any { it in text } || personal.containsMatchIn(text)
    }

    /** Before judging a sentence: it must contain the word being practised. */
    fun missingTarget(attempt: String, targets: List<TargetWord>): TargetWord? =
        targets.takeIf { it.isNotEmpty() }?.takeIf { list -> list.none { it.usedIn(attempt) } }?.first()

    /** Control characters and bidirectional overrides have no place in learner text. */
    fun sanitise(message: String): String = message.filterNot { it.isUnsafeControl() }.trim()
}

/** Checks on what comes out of the model before it is shown. */
object OutputGuard {
    private val link = Regex("(?i)\\b(https?://|www\\.)\\S+")

    /** The text ready to show, or null when it must not be shown. */
    fun clean(text: String): String? {
        if (link.containsMatchIn(text) || "```" in text) return null
        return text.filterNot { it.isUnsafeControl() }
    }

    private val heading = Regex("(?m)^ {0,3}#{1,6} +")
    private val bullet = Regex("(?m)^( *)[*-] +")
    private val emphasis = Regex("(?<![\\p{L}\\p{N}*])\\*(?=\\S)([^*\n]+?)(?<=\\S)\\*(?![\\p{L}\\p{N}*])")

    /** Streaming text is filtered piece by piece; links are removed rather than shown. */
    fun stream(text: String): String = plain(link.replace(text.filterNot { it.isUnsafeControl() }, "[link removed]"))

    /** The screen shows plain text, so markdown marks are dropped and list marks become bullets. */
    private fun plain(text: String): String = text
        .replace("**", "")
        .replace("`", "")
        .replace(heading, "")
        .replace(bullet, "$1• ")
        .replace(emphasis, "$1")
}

private fun Char.isUnsafeControl(): Boolean =
    (isISOControl() && this != '\n' && this != '\t') || this in '\u202A'..'\u202E' || this in '\u2066'..'\u2069'
