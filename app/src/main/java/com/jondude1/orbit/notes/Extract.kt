package com.jondude1.orbit.notes

/** Reads structure out of plain writing: where one thought ends and the next starts, and what's a to-do. */
object Extract {
    /** Saying "next note" or "new thought" while dictating starts another note. */
    private val spokenBreak = Regex("(?i)(?:^|[\\s,.;:!?])(?:new|next|another) (?:note|thought)(?=$|[\\s,.;:!?])[\\s,.;:!?]*")
    // Boxes ("[ ]", "[x]") are kept: they mark to-dos.
    private val bullet = Regex("^\\s*(?:[-*•–—]+|\\d{1,3}[.)])\\s+")
    private val box = Regex("^(?:\\[[ xX]?]|☐|☑|✓|✔)\\s*")

    /**
     * Splits what was typed or said into separate notes. With [perLine], every
     * line is its own note (bullets and numbers are dropped); without it, the
     * whole entry is one note. Spoken breaks always split.
     */
    fun split(text: String, perLine: Boolean): List<String> {
        val parts = spokenBreak.split(text.replace("\r\n", "\n"))
        val out = mutableListOf<String>()
        for (part in parts) {
            if (perLine) {
                part.lines().map { strip(it) }.filter { it.isNotEmpty() }.forEach(out::add)
            } else {
                val whole = part.lines().joinToString("\n") { it.trimEnd() }.trim()
                if (whole.isNotEmpty()) out += whole
            }
        }
        return out.map { part ->
            val lead = box.find(part)?.value.orEmpty()
            lead + capitalize(part.substring(lead.length))
        }
    }

    private fun strip(line: String): String = line.replace(bullet, "").trim()

    private val checkbox = Regex("^(?:\\[ ?]|☐|todo\\b[:\\s-]*|to[- ]do\\s*[:-])\\s*", RegexOption.IGNORE_CASE)
    private val firstPerson = Regex(
        "^(?:(?:and|so|also|oh|ok|okay|then)[, ]+)*(?:i\\s+)?(?:really\\s+|still\\s+|also\\s+)?" +
            "(?:need to|have to|got to|gotta|must|ought to|remember to|don'?t forget to|should remember to|have got to|'ve got to|ve got to)\\s+(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val midNeed = Regex("\\b(?:needs|has) to be\\b", RegexOption.IGNORE_CASE)
    private val verbs = setOf(
        "call", "text", "email", "e-mail", "buy", "order", "book", "schedule", "pay", "pick", "send", "ask",
        "tell", "check", "fix", "measure", "print", "install", "clean", "return", "research", "look", "find",
        "finish", "cancel", "renew", "sign", "file", "mail", "reply", "follow", "grab", "get", "replace",
        "update", "set", "write", "make", "test", "try", "move", "plan", "message", "ping", "submit", "charge",
    )

    private val ticked = Regex("^(?:\\[[xX]]|☑|✓|✔)\\s*")

    /** Things to do written in a note, in the person's words, without "I need to" and the like. */
    fun todos(text: String): List<NoteTodo> {
        val found = mutableListOf<NoteTodo>()
        for (line in text.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            // A box, ticked or not, marks the whole line as a to-do, even with a full stop inside.
            if (ticked.containsMatchIn(trimmed)) {
                found += NoteTodo(trimmed.replace(ticked, "").trim(), done = true)
                continue
            }
            if (checkbox.containsMatchIn(trimmed) && !trimmed.endsWith("?")) {
                found += NoteTodo(trimmed.replace(checkbox, "").trim())
                continue
            }
            for (sentence in sentences(strip(trimmed))) todoIn(sentence)?.let { found += NoteTodo(it) }
        }
        return found.map { it.copy(text = capitalize(it.text.trimEnd('.', '!', ',', ';', ' ').take(140))) }
            .filter { it.text.length >= 3 }
            .distinctBy { it.text.lowercase() }
    }

    private fun sentences(line: String): List<String> =
        line.split(Regex("(?<=[.!;])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }

    private fun todoIn(s: String): String? {
        if (s.endsWith("?")) return null
        firstPerson.find(s)?.let { return it.groupValues[1] }
        if (midNeed.containsMatchIn(s)) return s
        val words = Words.raw(s)
        val first = s.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()?.trim(',', ':') ?: return null
        if (first in verbs && words.size in 2..16) return s
        return null
    }

    /** Keeps ticks on to-dos that are still written the same way after an edit. */
    fun keepDone(old: List<NoteTodo>, fresh: List<NoteTodo>): List<NoteTodo> {
        val done = old.filter { it.done }.map { it.text.lowercase() }.toSet()
        return fresh.map { if (it.text.lowercase() in done) it.copy(done = true) else it }
    }

    private fun capitalize(s: String): String = s.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}
